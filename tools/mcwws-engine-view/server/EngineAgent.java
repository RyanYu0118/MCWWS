import java.io.*;
import java.lang.classfile.*;
import java.lang.instrument.*;
import java.security.*;
import java.util.*;
import java.util.jar.*;

public final class EngineAgent implements ClassFileTransformer {
    static final String TARGET = "net/minecraft/server/level/ServerLevel";

    public static void premain(String args, Instrumentation instrumentation) {
        instrumentation.addTransformer(new EngineAgent());
    }

    public byte[] transform(ClassLoader loader, String name, Class<?> type, ProtectionDomain domain, byte[] data) {
        if (!TARGET.equals(name)) return null;
        try {
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
            if (!hash.equals(new String(resource("server.sha256")).trim())) {
                System.err.println("[MCWWS] Unknown Paper build, keeping standard random ticks");
                return null;
            }
            var cf = ClassFile.of();
            var original = cf.parse(data);
            var policy = cf.parse(resource("HeightPolicy.class")).methods().stream()
                .filter(m -> m.methodName().equalsString("mcwwsSectionLimit")).findFirst().orElseThrow();
            int[] sites = {0};
            var patch = ClassTransform.transformingMethodBodies(m -> m.methodName().equalsString("optimiseRandomTick"),
                (builder, element) -> {
                    builder.with(element);
                    if (element instanceof Instruction ins && ins.opcode() == Opcode.ARRAYLENGTH) {
                        sites[0]++;
                        builder.aload(0).invokestatic(original.thisClass().asSymbol(), "mcwwsSectionLimit", policy.methodTypeSymbol());
                    }
                });
            byte[] result = cf.transformClass(original, patch.andThen(ClassTransform.endHandler(b -> b.with(policy))));
            if (sites[0] != 1) throw new IllegalStateException("unexpected loop count");
            System.out.println("[MCWWS] Engine random tick limit loaded");
            return result;
        } catch (Exception ex) {
            ex.printStackTrace();
            return null;
        }
    }

    static byte[] resource(String name) throws IOException {
        try (var stream = EngineAgent.class.getResourceAsStream("/" + name)) {
            return stream.readAllBytes();
        }
    }

    public static void main(String[] args) throws Exception {
        try (var jar = new JarFile(args[0])) {
            byte[] bytes = jar.getInputStream(jar.getJarEntry(TARGET + ".class")).readAllBytes();
            var out = new EngineAgent().transform(null, TARGET, null, null, bytes);
            if (out == null) throw new AssertionError("Patch not applied");
            var errors = ClassFile.of().verify(out);
            if (!errors.isEmpty()) throw errors.getFirst();
        }
    }
}
