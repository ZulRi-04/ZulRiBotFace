@echo off
chcp 65001 >nul
echo ========================================
echo   Configurando iconos del launcher
echo ========================================
echo.

cd /d D:\programacion\ZulRiBotFace

REM Verificar que el logo existe
if not exist "app\src\main\assets\logo.png" (
    echo ERROR: No se encontro logo.png
    echo Coloca tu logo.png en: app\src\main\assets\
    pause
    exit /b 1
)

echo [1/5] Borrando archivos viejos...
del /q "app\src\main\res\mipmap-mdpi\ic_launcher*" 2>nul
del /q "app\src\main\res\mipmap-hdpi\ic_launcher*" 2>nul
del /q "app\src\main\res\mipmap-xhdpi\ic_launcher*" 2>nul
del /q "app\src\main\res\mipmap-xxhdpi\ic_launcher*" 2>nul
del /q "app\src\main\res\mipmap-xxxhdpi\ic_launcher*" 2>nul
rmdir /s /q "app\src\main\res\mipmap-anydpi-v26" 2>nul
echo Listo.

echo [2/5] Creando carpetas...
mkdir "app\src\main\res\mipmap-mdpi" 2>nul
mkdir "app\src\main\res\mipmap-hdpi" 2>nul
mkdir "app\src\main\res\mipmap-xhdpi" 2>nul
mkdir "app\src\main\res\mipmap-xxhdpi" 2>nul
mkdir "app\src\main\res\mipmap-xxxhdpi" 2>nul
mkdir "app\src\main\res\mipmap-anydpi-v26" 2>nul
mkdir "app\src\main\res\values" 2>nul
echo Listo.

echo [3/5] Copiando logo a todas las carpetas mipmap (solo PNG)...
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

echo [4/5] Creando XML en carpeta anydpi-v26...

(
echo ^<?xml version="1.0" encoding="utf-8"?^>
echo ^<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android"^>
echo     ^<background android:drawable="@color/ic_launcher_background"/^>
echo     ^<foreground android:drawable="@mipmap/ic_launcher"/^>
echo ^</adaptive-icon^>
) > "app\src\main\res\mipmap-anydpi-v26\ic_launcher.xml"

copy /y "app\src\main\res\mipmap-anydpi-v26\ic_launcher.xml" "app\src\main\res\mipmap-anydpi-v26\ic_launcher_round.xml" >nul
echo Listo.

echo [5/5] Creando colors.xml...
(
echo ^<?xml version="1.0" encoding="utf-8"?^>
echo ^<resources^>
echo     ^<color name="ic_launcher_background"^>#667eea^</color^>
echo ^</resources^>
) > "app\src\main\res\values\colors.xml"
echo Listo.

echo.
echo ========================================
echo   TODO LISTO - Iconos configurados
echo ========================================
echo.
pause