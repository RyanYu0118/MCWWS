import java.io.*;
import java.lang.classfile.*;
import java.lang.classfile.instruction.*;
import java.lang.constant.*;
import java.lang.instrument.*;
import java.security.*;
import java.util.*;
import java.util.jar.*;

public final class EngineAgent implements ClassFileTransformer {
    static final String SERVER = "net/minecraft/server/level/ServerLevel";
    static final String TICKS = "net/minecraft/world/ticks/LevelTicks";
    static final ClassDesc WORLD = ClassDesc.ofInternalName(SERVER);
    static final ClassDesc QUEUE = ClassDesc.ofInternalName(TICKS);
    static final ClassDesc TICK = ClassDesc.of("net.minecraft.world.ticks.ScheduledTick");
    static final ClassDesc CONSUMER = ClassDesc.of("java.util.function.BiConsumer");
    static final ClassDesc POS = ClassDesc.of("net.minecraft.core.BlockPos");
    static final ClassDesc ENTITY = ClassDesc.of("net.minecraft.world.entity.Entity");
    static final ClassDesc POLICY = ClassDesc.of("HeightPolicy");
    static final MethodTypeDesc TICK_METHOD = MethodTypeDesc.of(ConstantDescs.CD_void,
            ConstantDescs.CD_long, ConstantDescs.CD_int, CONSUMER);

    public static void premain(String args, Instrumentation instrumentation) {
        instrumentation.addTransformer(new EngineAgent());
    }

    public byte[] transform(ClassLoader loader, String name, Class<?> type, ProtectionDomain domain, byte[] data) {
        if (!SERVER.equals(name) && !TICKS.equals(name)) return null;
        try {
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
            if (!hash.equals(new String(resource(SERVER.equals(name) ? "server.sha256" : "ticks.sha256")).trim())) {
                System.err.println("[MCWWS] Unknown class version, high-altitude patch skipped for " + name);
                return null;
            }
            var cf = ClassFile.of();
            var original = cf.parse(data);
            var patched = SERVER.equals(name) ? patchServer(cf, original) : patchTicks(cf, original);
            System.out.println("[MCWWS] Engine sleep patch loaded: " + name);
            return patched;
        } catch (Exception ex) {
            ex.printStackTrace();
            return null;
        }
    }

    static byte[] patchServer(ClassFile cf, ClassModel original) throws IOException {
        var policy = cf.parse(resource("HeightPolicy.class"));
        int[] sites = new int[3];
        ClassTransform patch = (clazz, member) -> {
            if (!(member instanceof MethodModel model)) {
                clazz.with(member);
                return;
            }
            String name = model.methodName().stringValue();
            if (!List.of("tickNonPassenger", "optimiseRandomTick", "tick").contains(name)) {
                clazz.with(member);
                return;
            }
            clazz.transformMethod(model, (method, element) -> {
                if (!(element instanceof CodeModel code)) {
                    method.with(element);
                    return;
                }
                method.withCode(body -> {
                    if (name.equals("tickNonPassenger")) {
                        sites[0]++;
                        var run = body.newLabel();
                        body.aload(0).aload(0).aload(1)
                                .invokevirtual(WORLD, "mcwwsPauseEntity",
                                        MethodTypeDesc.of(ConstantDescs.CD_boolean, WORLD, ENTITY))
                                .ifeq(run).return_().labelBinding(run);
                    }
                    body.transforming((out, instruction) -> {
                        if (name.equals("optimiseRandomTick") && instruction instanceof Instruction ins
                                && ins.opcode() == Opcode.ARRAYLENGTH) {
                            sites[1]++;
                            out.with(instruction);
                            out.aload(0).invokestatic(WORLD, "mcwwsSectionLimit",
                                    MethodTypeDesc.of(ConstantDescs.CD_int, ConstantDescs.CD_int, WORLD));
                        } else if (name.equals("tick") && instruction instanceof InvokeInstruction call
                                && call.owner().asSymbol().equals(QUEUE) && call.name().equalsString("tick")
                                && call.typeSymbol().equals(TICK_METHOD)) {
                            sites[2]++;
                            // Original stack is queue, time, limit, callback.
                            out.aload(0).invokevirtual(QUEUE, "mcwwsTick",
                                    TICK_METHOD.insertParameterTypes(3, WORLD));
                        } else {
                            out.with(instruction);
                        }
                    }, sink -> code.forEach(sink::with));
                });
            });
        };
        byte[] result = cf.transformClass(original, patch.andThen(ClassTransform.endHandler(builder -> {
            builder.withField("mcwwsAwakeUntil", ConstantDescs.CD_long.arrayType(), ClassFile.ACC_PRIVATE);
            for (var method : policy.methods()) {
                if (!method.methodName().stringValue().startsWith("mcwws")) continue;
                builder.withMethodBody(method.methodName().stringValue(), method.methodTypeSymbol(),
                        method.flags().flagsMask(), code -> code.transforming((out, element) -> {
                    if (element instanceof InvokeInstruction call && call.owner().asSymbol().equals(POLICY)) {
                        out.invoke(call.opcode(), WORLD, call.name().stringValue(), call.typeSymbol(), false);
                    } else if (element instanceof FieldInstruction field && field.owner().asSymbol().equals(POLICY)) {
                        out.fieldAccess(field.opcode(), WORLD, field.name().stringValue(), field.typeSymbol());
                    } else {
                        out.with(element);
                    }
                }, sink -> method.code().orElseThrow().forEach(sink::with)));
            }
        })));
        if (!Arrays.equals(sites, new int[]{1, 1, 2})) throw new IllegalStateException(Arrays.toString(sites));
        return result;
    }

    static byte[] patchTicks(ClassFile cf, ClassModel original) {
        int[] sites = {0};
        var patch = ClassTransform.transformingMethodBodies(m -> m.methodName().equalsString("runCollectedTicks"),
                (out, element) -> {
            if (!(element instanceof InvokeInstruction call) || !call.owner().asSymbol().equals(CONSUMER)
                    || !call.name().equalsString("accept")) {
                out.with(element);
                return;
            }
            sites[0]++;
            var vanilla = out.newLabel();
            var end = out.newLabel();
            out.aload(0).getfield(QUEUE, "mcwwsWorld", WORLD).ifnull(vanilla);
            out.pop().pop().pop(); // Replace callback/position/type on the stack with the policy call arguments.
            out.aload(0).getfield(QUEUE, "mcwwsWorld", WORLD)
                    .aload(1)
                    .aload(2).invokevirtual(TICK, "pos", MethodTypeDesc.of(POS))
                    .aload(2).invokevirtual(TICK, "type", MethodTypeDesc.of(ConstantDescs.CD_Object))
                    .aload(0).aload(2)
                    .aload(0).getfield(QUEUE, "mcwwsWorld", WORLD)
                    .aload(0).getfield(QUEUE, "mcwwsTime", ConstantDescs.CD_long)
                    .aload(0).getfield(QUEUE, "mcwwsBudget", ConstantDescs.CD_int)
                    .invokevirtual(WORLD, "mcwwsDispatch", MethodTypeDesc.of(ConstantDescs.CD_int,
                            CONSUMER, POS, ConstantDescs.CD_Object, QUEUE, TICK, WORLD,
                            ConstantDescs.CD_long, ConstantDescs.CD_int))
                    .aload(0).swap().putfield(QUEUE, "mcwwsBudget", ConstantDescs.CD_int)
                    .goto_(end).labelBinding(vanilla).with(element).labelBinding(end);
        });
        byte[] result = cf.transformClass(original, patch.andThen(ClassTransform.endHandler(builder -> {
            builder.withField("mcwwsWorld", WORLD, ClassFile.ACC_PRIVATE);
            builder.withField("mcwwsTime", ConstantDescs.CD_long, ClassFile.ACC_PRIVATE);
            builder.withField("mcwwsBudget", ConstantDescs.CD_int, ClassFile.ACC_PRIVATE);
            builder.withMethodBody("mcwwsTick", TICK_METHOD.insertParameterTypes(3, WORLD), ClassFile.ACC_PUBLIC, code -> {
                code.aload(0).aload(5).putfield(QUEUE, "mcwwsWorld", WORLD)
                        .aload(0).lload(1).putfield(QUEUE, "mcwwsTime", ConstantDescs.CD_long)
                        .aload(0).bipush(64).putfield(QUEUE, "mcwwsBudget", ConstantDescs.CD_int)
                        .aload(0).lload(1).iload(3).aload(4).invokevirtual(QUEUE, "tick", TICK_METHOD)
                        .aload(0).aconst_null().putfield(QUEUE, "mcwwsWorld", WORLD).return_();
            });
        })));
        if (sites[0] != 1) throw new IllegalStateException("unexpected dispatch count: " + sites[0]);
        return result;
    }

    static byte[] resource(String name) throws IOException {
        try (var stream = EngineAgent.class.getResourceAsStream("/" + name)) {
            return stream.readAllBytes();
        }
    }

    public static void main(String[] args) throws Exception {
        try (var jar = new JarFile(args[0])) {
            for (String name : List.of(SERVER, TICKS)) {
                byte[] bytes = jar.getInputStream(jar.getJarEntry(name + ".class")).readAllBytes();
                var out = new EngineAgent().transform(null, name, null, null, bytes);
                if (out == null) throw new AssertionError("Patch not applied: " + name);
                var errors = ClassFile.of().verify(out);
                if (!errors.isEmpty()) throw errors.getFirst();
                var loaded = Class.forName(name.replace('/', '.'), false, EngineAgent.class.getClassLoader());
                String expected = name.equals(SERVER) ? "mcwwsDispatch" : "mcwwsTick";
                if (Arrays.stream(loaded.getDeclaredMethods()).noneMatch(m -> m.getName().equals(expected))) {
                    throw new AssertionError("JVM did not load transformed " + name);
                }
            }
        }
    }
}
