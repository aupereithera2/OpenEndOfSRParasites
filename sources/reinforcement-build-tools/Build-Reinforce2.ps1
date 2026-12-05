param(
    [Parameter(Mandatory)][string]$InputJar,
    [Parameter(Mandatory)][string]$OutputJar,
    [Parameter(Mandatory)][string]$WorkDirectory,
    [string]$JavaHome=$env:JAVA_HOME,
    [string]$MinecraftHome=$env:MINECRAFT_HOME,
    [string]$Gcc='gcc.exe',
    [switch]$SkipObfuscation,
    [string]$ReleaseVersion=''
)
$ErrorActionPreference='Stop'
$root=(Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..\base')).Path
$inputPath=(Resolve-Path -LiteralPath $InputJar).Path
$outputPath=$ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputJar)
$work=$ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($WorkDirectory)
if((Test-Path -LiteralPath $outputPath) -or (Test-Path -LiteralPath $work)){
    throw 'Use fresh output and work paths'
}

$componentRoot = $work + '.components'
& (Join-Path $PSScriptRoot '..\..\Build-Components.ps1') -OutputDirectory $componentRoot -JavaHome $JavaHome -MinecraftHome $MinecraftHome -Gcc $Gcc
if (!$?) { throw 'Unified component verification failed; no final JAR was claimed' }
$java=Join-Path $JavaHome 'bin\java.exe'
$javac=Join-Path $JavaHome 'bin\javac.exe'
$mc=$MinecraftHome
$deps=@("$root\deps\asm\*","$root\deps\zip4j\zip4j-2.11.5.jar","$root\baseline\inner.jar",
    "$mc\libraries\net\minecraftforge\forge\1.20.1-47.4.20\forge-1.20.1-47.4.20-universal.jar",
    "$mc\libraries\net\minecraftforge\fmlloader\1.20.1-47.4.20\fmlloader-1.20.1-47.4.20.jar",
    "$mc\libraries\net\minecraftforge\eventbus\6.2.33\eventbus-6.2.33.jar",
    "$mc\libraries\net\minecraftforge\forgespi\7.0.1\forgespi-7.0.1.jar",
    "$mc\libraries\cpw\mods\modlauncher\10.0.9\modlauncher-10.0.9.jar",
    "$mc\libraries\net\minecraft\client\1.20.1-20230612.114412\client-1.20.1-20230612.114412-srg.jar",
    "$mc\libraries\org\joml\joml\1.10.5\joml-1.10.5.jar",
    "$mc\libraries\org\lwjgl\lwjgl\3.3.1\lwjgl-3.3.1.jar",
    "$mc\libraries\org\lwjgl\lwjgl-glfw\3.3.1\lwjgl-glfw-3.3.1.jar",
    "$mc\libraries\org\lwjgl\lwjgl-opengl\3.3.1\lwjgl-opengl-3.3.1.jar") -join ';'
$classes="$work\classes"
New-Item -ItemType Directory -Path $classes -Force | Out-Null
$sources=(Get-ChildItem -LiteralPath "$PSScriptRoot\..\src" -Recurse -File -Filter '*.java').FullName
& $javac -source 8 -target 8 -encoding UTF-8 -proc:none -cp $deps -d $classes $sources
if($LASTEXITCODE){throw 'Protection class compilation failed'}
$helpers=@("$PSScriptRoot\PackReinforce2.java","$PSScriptRoot\PackageBodyArchive.java",
    "$PSScriptRoot\..\src\transcen\boot\reinforce2\BodyArchive.java",
    "$PSScriptRoot\TranscenPackage.java","$PSScriptRoot\ProtectReinforce2.java",
    "$PSScriptRoot\SealedAuthorityWriter.java","$PSScriptRoot\BuildMixinPlatformCatalog.java","$PSScriptRoot\GenerateNativeAllowlist.java","$PSScriptRoot\BuildOwnPatchAuthority.java")
& $javac --release 17 -encoding UTF-8 -cp "$classes;$deps" -d $classes $helpers
if($LASTEXITCODE){throw 'Protection packager compilation failed'}
$cp="$classes;$deps"
$staged="$work\staged.jar"
& $java -cp $cp BuildMixinPlatformCatalog "$MinecraftHome\libraries" $classes
if($LASTEXITCODE){throw 'Pinned platform target catalog generation failed'}
& $java -cp $cp PackReinforce2 $inputPath $classes $staged "$root\deps\asm\asm-analysis-9.8.jar" $ReleaseVersion
if($LASTEXITCODE){throw 'Protection packaging failed'}
if(!$SkipObfuscation) {
$plain="$work\reinforce2-input.jar"
$transformed="$work\reinforce2-obfuscated.jar"
& $java -cp $cp ProtectReinforce2 extract $staged $plain "$work\runtime-library.jar"
if($LASTEXITCODE){throw 'Protection strong-pass extraction failed'}

$settings=@(
    '--preset','maximum','--flatten','--seed','3303','--fixed-time','--soft-keep-public-api',
    '--set','classEncryption.enabled=false','--set','classEncryption.nativeKey.fallback=true',
    '--set','integrity.enabled=false','--set','vm2.enabled=false','--set','methodVirtualization.enabled=false',
    '--set','renamer.renameClasses=false','--set','renamer.repackage=false','--set','renamer.strategy=disguise',
    '--set','string.engine=chacha20','--set','string.strength=3','--set','string.encryptAll=true',
    '--set','string.wipe=true','--set','string.stackTraceHide=true','--set','string.split=true','--set','string.splitParts=3',
    '--set','string.allowKeylessFallback=true','--set','mba.depth=3','--set','exception.level=3',
    '--set','decompilerNoise.level=2','--set','flow.entryShuffle=true','--set','flow.crossClass=true','--set','flow.mbaPredicates=true',
    '--set','debugInfo.enabled=false','--set','runtime.package=transcen.reinforced.strings',
    '--set','invokeWrapper.enabled=true')
& $java -jar "$root\deps\umbra\umbra.jar" -i $plain -o $transformed --lib "$work\runtime-library.jar" --mapping "$work\reinforce2-mapping.txt" --report-json "$work\reinforce2-report.json" @settings
if($LASTEXITCODE){throw 'Maximum protection obfuscation failed'}
$strong="$work\strong-staged.jar"
& $java -cp $cp ProtectReinforce2 finish $staged $transformed $strong
if($LASTEXITCODE){throw 'Strong protection assembly failed'}
$staged=$strong
} else {
    Write-Output 'Diagnostic build: reinforce2 obfuscation explicitly skipped; protection logic and encrypted main body retained'
}
& $java -cp $cp PackageBodyArchive $staged "$work\transcen_authority.h" --authority
if($LASTEXITCODE){throw 'Protection authority generation failed'}
& $java -cp $cp BuildOwnPatchAuthority $staged "$work\own_patch_authority.h"
if($LASTEXITCODE){throw 'Own native patch identity generation failed'}
Copy-Item -LiteralPath "$PSScriptRoot\..\native\reinforced_native.c" -Destination "$work\reinforced_native.c"
$minhook="$root\deps\minhook"
$dll="$work\transcen_reinforced.dll"
& $Gcc -O2 -Wall -shared -static-libgcc -DMINHOOK_STATIC -o $dll "$work\reinforced_native.c" "$PSScriptRoot\..\native\reinforce2.c" "$minhook\src\buffer.c" "$minhook\src\hook.c" "$minhook\src\trampoline.c" "$minhook\src\hde\hde64.c" "-I$work" "-I$PSScriptRoot\..\native" "-I$root\native" "-I$JavaHome\include" "-I$JavaHome\include\win32" "-I$minhook\include" "-I$minhook\src" -lbcrypt -ladvapi32
if($LASTEXITCODE){throw 'Protection native compilation failed'}
& (Join-Path (Split-Path $Gcc -Parent) 'strip.exe') --strip-unneeded $dll
if($LASTEXITCODE){throw 'Native symbol stripping failed'}
& $java -cp $cp PackageBodyArchive $staged $outputPath $dll
if($LASTEXITCODE){throw 'Final protection assembly failed'}
