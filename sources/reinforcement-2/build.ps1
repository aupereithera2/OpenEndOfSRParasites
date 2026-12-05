param(
    [string]$JavaHome=$env:JAVA_HOME,
    [string]$MinecraftHome=$env:MINECRAFT_HOME,
    [string]$Gcc='gcc.exe',
    [ValidateSet('47.4.15','47.4.20')]
    [string]$ForgeVersion='47.4.15',
    [ValidatePattern('^[0-9]+\.[0-9]+(?:final)?$')]
    [string]$ReleaseVersion='3.3final',
    [string[]]$RuntimeJavaHomes=@()
)
$ErrorActionPreference='Stop'
$root=$PSScriptRoot
if((Get-FileHash -LiteralPath "$root\baseline\installed.jar" -Algorithm SHA256).Hash -ne '5F7A388AA53177CA6A86399C639D01513FEFCFF0497D18BAE4EFA3FC9A330766'){throw 'Installed baseline hash mismatch'}
$java=Join-Path $JavaHome 'bin'
$mc=$MinecraftHome
$forgeCoordinate="1.20.1-$ForgeVersion"
$asmVersion='9.8'
$eventBusVersion='6.0.5'
if($ForgeVersion -eq '47.4.20'){
    $asmVersion='9.9.1'
    $eventBusVersion='6.2.33'
}
$asm=@('asm','asm-tree','asm-commons','asm-util','asm-analysis') | ForEach-Object {
    $external=Join-Path $mc "libraries\org\ow2\asm\$_\$asmVersion\$_-$asmVersion.jar"
    if($asmVersion -eq '9.8' -and !(Test-Path -LiteralPath $external)){Join-Path $root "deps\asm\$_-9.8.jar"}else{$external}
}
$dependencies=@($asm)+@(
    "$mc\libraries\net\minecraftforge\forge\$forgeCoordinate\forge-$forgeCoordinate-universal.jar",
    "$mc\libraries\net\minecraftforge\eventbus\$eventBusVersion\eventbus-$eventBusVersion.jar",
    "$mc\libraries\net\minecraftforge\fmlloader\$forgeCoordinate\fmlloader-$forgeCoordinate.jar",
    "$mc\libraries\net\minecraftforge\forgespi\7.0.1\forgespi-7.0.1.jar",
    "$mc\libraries\cpw\mods\modlauncher\10.0.9\modlauncher-10.0.9.jar",
    "$mc\libraries\net\minecraft\client\1.20.1-20230612.114412\client-1.20.1-20230612.114412-srg.jar"
) + @(
    "$root\baseline\inner.jar",
    "$mc\libraries\org\joml\joml\1.10.5\joml-1.10.5.jar",
    "$mc\libraries\org\lwjgl\lwjgl\3.3.1\lwjgl-3.3.1.jar",
    "$mc\libraries\org\lwjgl\lwjgl-glfw\3.3.1\lwjgl-glfw-3.3.1.jar",
    "$mc\libraries\org\lwjgl\lwjgl-opengl\3.3.1\lwjgl-opengl-3.3.1.jar"
)
foreach($file in $dependencies){
    if(!(Test-Path -LiteralPath $file -PathType Leaf)){throw "Missing Forge $ForgeVersion build dependency: $file"}
}
$classpath=$dependencies -join ';'
New-Item -ItemType Directory -Path "$root\classes","$root\build-classes" -Force | Out-Null
foreach($folder in @('classes','build-classes')){
    Get-ChildItem -LiteralPath (Join-Path $root $folder) -Recurse -Filter '*.class' -File | ForEach-Object {Remove-Item -LiteralPath $_.FullName}
}
$archiveSource=Join-Path $root 'src\transcen\boot\reinforce2\BodyArchive.java'
$sources=Get-ChildItem -LiteralPath "$root\src" -Recurse -Filter '*.java' | Where-Object {$_.FullName -ne $archiveSource} | ForEach-Object FullName
& "$java\javac.exe" -source 8 -target 8 -encoding UTF-8 -proc:none -cp $classpath -d "$root\classes" $sources
if($LASTEXITCODE -ne 0){throw 'Java 8 syntax compilation failed'}
& "$java\javac.exe" -source 8 -target 8 -encoding UTF-8 -cp ($asm -join ';') -d "$root\build-classes" "$root\build\TranscenPackage.java"
if($LASTEXITCODE -ne 0){throw 'Packager compilation failed'}
& "$java\java.exe" -cp ("$root\build-classes;"+($asm -join ';')) TranscenPackage $root --authority
if($LASTEXITCODE -ne 0){throw 'Own-class authority generation failed'}
$nativeBase=Join-Path $root 'deps\minhook'
$strip=Join-Path (Split-Path $Gcc -Parent) 'strip.exe'
if(!(Test-Path -LiteralPath $strip -PathType Leaf)){throw 'MinGW strip.exe is missing'}
& $Gcc -O2 -Wall -shared -static-libgcc -o "$root\native\offscreen-overlay.dll" "$root\native\offscreen_overlay.c" "-I$JavaHome\include" "-I$JavaHome\include\win32" -luser32 -lgdi32
if($LASTEXITCODE -ne 0){throw 'Offscreen overlay compilation failed'}
& $strip --strip-unneeded "$root\native\offscreen-overlay.dll"
if($LASTEXITCODE -ne 0){throw 'Offscreen overlay stripping failed'}
& "$java\javac.exe" -encoding UTF-8 -d "$root\build-classes" "$root\build\GenerateNativeAllowlist.java"
if($LASTEXITCODE -ne 0){throw 'Whitelist generator compilation failed'}
$allowArguments=@("$root\native\reinforce2-allowlist.h","$root\release\whitelist-check\allowlist.tsv",'--archive',"$root\baseline\installed.jar",'--file',"$root\native\offscreen-overlay.dll")
foreach($homePath in (@($JavaHome)+$RuntimeJavaHomes | Select-Object -Unique)){$allowArguments+=@('--tree',(Join-Path $homePath 'bin'))}
$systemDirectory=[Environment]::SystemDirectory
$allowArguments+=@('--flat',$systemDirectory)
foreach($component in @('wbem','Speech','Speech_OneCore')){
    $componentRoot=Join-Path $systemDirectory $component
    if(Test-Path -LiteralPath $componentRoot){$allowArguments+=@('--tree',$componentRoot)}
}
$driverStore=Join-Path $systemDirectory 'DriverStore\FileRepository'
if(Test-Path -LiteralPath $driverStore){$allowArguments+=@('--tree',$driverStore)}
$sideBySide=Join-Path $env:SystemRoot 'WinSxS'
Get-ChildItem -LiteralPath $sideBySide -Directory | Where-Object {$_.Name -like 'amd64_microsoft.vc*' -or $_.Name -like 'amd64_microsoft.windows.common-controls_*'} | ForEach-Object {$allowArguments+=@('--tree',$_.FullName)}
foreach($folder in @("$mc\libraries\org\lwjgl","$mc\libraries\net\java\dev\jna\jna","$mc\libraries\com\mojang\text2speech")){
    Get-ChildItem -LiteralPath $folder -Recurse -Filter '*.jar' -File | Where-Object {$_.Name -like '*natives-windows*.jar' -or $_.Name -like 'jna-*.jar' -or $_.Name -like 'text2speech-*.jar'} | ForEach-Object {$allowArguments+=@('--archive',$_.FullName)}
}
& "$java\java.exe" -cp "$root\build-classes" GenerateNativeAllowlist @allowArguments
if($LASTEXITCODE -ne 0){throw 'Native allowlist generation failed'}
& $Gcc -O2 -Wall -shared -static-libgcc -DMINHOOK_STATIC -o "$root\native\transcen_reinforced.dll" "$root\native\reinforced_native.c" "$root\native\reinforce2.c" "$nativeBase\src\buffer.c" "$nativeBase\src\hook.c" "$nativeBase\src\trampoline.c" "$nativeBase\src\hde\hde64.c" "-I$JavaHome\include" "-I$JavaHome\include\win32" "-I$nativeBase\include" "-I$nativeBase\src" -lbcrypt
if($LASTEXITCODE -ne 0){throw 'Native compilation failed'}
& $strip --strip-unneeded "$root\native\transcen_reinforced.dll"
if($LASTEXITCODE -ne 0){throw 'Native guard stripping failed'}
& "$java\java.exe" "-Dtranscen.release.version=$ReleaseVersion" -cp ("$root\build-classes;"+($asm -join ';')) TranscenPackage $root
if($LASTEXITCODE -ne 0){throw 'Packaging failed'}
