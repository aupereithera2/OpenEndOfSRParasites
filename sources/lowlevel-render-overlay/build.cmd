@echo off
setlocal
set GCC=gcc.exe
set OBJCOPY=objcopy.exe
cd /d "%~dp0"

if not "%~1"=="" (
    copy /y "%~1" img.jpg >nul || goto :fail
)

if not exist img.jpg (
    echo [x] img.jpg not found. Pass a picture path as the first argument.
    goto :fail
)

echo [1/3] turning img.jpg into an object file
"%OBJCOPY%" -I binary -O pe-x86-64 -B i386:x86-64 img.jpg img.o || goto :fail

echo [2/3] compiling
"%GCC%" -nostdlib -ffreestanding -fno-builtin -fno-stack-protector -fno-math-errno ^
        -mno-stack-arg-probe -O2 -o overlay.exe overlay.c img.o ^
        -luser32 -lgdi32 -lkernel32 -Wl,--entry=entry -Wl,--subsystem,windows || goto :fail

echo [3/3] done
for %%A in (overlay.exe) do echo     %%A  %%~zA bytes
echo.
echo Behaviour: silent on launch, 60s later renders the picture for 5s, then exits.
exit /b 0

:fail
echo BUILD FAILED
exit /b 1
