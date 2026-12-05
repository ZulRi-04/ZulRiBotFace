@echo off
chcp 65001 >nul
echo ========================================
echo   Configurando icono del launcher
echo ========================================
echo.

cd /d D:\programacion\ZulRiBotFace

if not exist "app\src\main\assets\logo.png" (
    echo ERROR: No se encontro logo.png
    pause
    exit /b 1
)

echo [1/3] Limpiando archivos viejos...
del /q "app\src\main\res\drawable\logo.png" 2>nul
rmdir /s /q "app\src\main\res\mipmap-mdpi" 2>nul
rmdir /s /q "app\src\main\res\mipmap-hdpi" 2>nul
rmdir /s /q "app\src\main\res\mipmap-xhdpi" 2>nul
rmdir /s /q "app\src\main\res\mipmap-xxhdpi" 2>nul
rmdir /s /q "app\src\main\res\mipmap-xxxhdpi" 2>nul
rmdir /s /q "app\src\main\res\mipmap-anydpi-v26" 2>nul
echo Listo.

echo [2/3] Creando carpetas y copiando logo...
mkdir "app\src\main\res\mipmap-mdpi" 2>nul
mkdir "app\src\main\res\mipmap-hdpi" 2>nul
mkdir "app\src\main\res\mipmap-xhdpi" 2>nul
mkdir "app\src\main\res\mipmap-xxhdpi" 2>nul
mkdir "app\src\main\res\mipmap-xxxhdpi" 2>nul
mkdir "app\src\main\res\mipmap-anydpi-v26" 2>nul

copy /y "app\src\main\assets\logo.png" "app\src\main\res\mipmap-mdpi\ic_launcher.png" >nul
copy /y "app\src\main\assets\logo.png" "app\src\main\res\mipmap-mdpi\ic_launcher_round.png" >nul
copy /y "app\src\main\assets\logo.png" "app\src\main\res\mipmap-hdpi\ic_launcher.png" >nul
copy /y "app\src\main\assets\logo.png" "app\src\main\res\mipmap-hdpi\ic_launcher_round.png" >nul
copy /y "app\src\main\assets\logo.png" "app\src\main\res\mipmap-xhdpi\ic_launcher.png" >nul
copy /y "app\src\main\assets\logo.png" "app\src\main\res\mipmap-xhdpi\ic_launcher_round.png" >nul
copy /y "app\src\main\assets\logo.png" "app\src\main\res\mipmap-xxhdpi\ic_launcher.png" >nul
copy /y "app\src\main\assets\logo.png" "app\src\main\res\mipmap-xxhdpi\ic_launcher_round.png" >nul
copy /y "app\src\main\assets\logo.png" "app\src\main\res\mipmap-xxxhdpi\ic_launcher.png" >nul
copy /y "app\src\main\assets\logo.png" "app\src\main\res\mipmap-xxxhdpi\ic_launcher_round.png" >nul
echo Listo.

echo [3/3] Creando XML en anydpi-v26...

(
echo ^<?xml version="1.0" encoding="utf-8"?^>
echo ^<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android"^>
echo     ^<background android:drawable="@color/ic_launcher_background"/^>
echo     ^<foreground android:drawable="@mipmap/ic_launcher"/^>
echo ^</adaptive-icon^>
) > "app\src\main\res\mipmap-anydpi-v26\ic_launcher.xml"

copy /y "app\src\main\res\mipmap-anydpi-v26\ic_launcher.xml" "app\src\main\res\mipmap-anydpi-v26\ic_launcher_round.xml" >nul

mkdir "app\src\main\res\values" 2>nul
(
echo ^<?xml version="1.0" encoding="utf-8"?^>
echo ^<resources^>
echo     ^<color name="ic_launcher_background"^>#667eea^</color^>
echo ^</resources^>
) > "app\src\main\res\values\colors.xml"

echo Listo.

echo.
echo ========================================
echo   TODO LISTO
echo ========================================
echo.
pause