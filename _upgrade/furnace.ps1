$cp=@((Get-ChildItem libraries/io/papermc/paper/paper-api/26.3*/*.jar).FullName,(Get-ChildItem plugins/Slimefun-*.jar).FullName)+(Get-ChildItem libraries/net/kyori,libraries/org/jetbrains,libraries/com/google/guava -Filter *.jar -Recurse | Sort-Object Name -Descending).FullName
javac -encoding UTF-8 -cp ($cp -join ';') -d _upgrade/furnace (Get-ChildItem MCWWS_SFurnaceFix/src -Recurse -Filter *.java).FullName
if (!$LASTEXITCODE) {jar cf plugins/MCWWS_SFurnaceFix-1.0.0.jar -C _upgrade/furnace . -C MCWWS_SFurnaceFix/src/main/resources .}
