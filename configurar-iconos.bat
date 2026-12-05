@echo off
chcp 65001 >nul
echo ========================================
echo   Configurando icono del launcher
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

echo [1/3] Creando carpeta drawable...
mkdir "app\src\main\res\drawable" 2>nul
echo Listo.

echo [2/3] Copiando logo a drawable...
copy /y "app\src\main\assets\logo.png" "app\src\main\res\drawable\logo.png" >nul
echo Listo.

echo [3/3] Limpiando archivos mipmap viejos...
del /q "app\src\main\res\mipmap-mdpi\ic_launcher*" 2>nul
del /q "app\src\main\res\mipmap-hdpi\ic_launcher*" 2>nul
del /q "app\src\main\res\mipmap-xhdpi\ic_launcher*" 2>nul
del /q "app\src\main\res\mipmap-xxhdpi\ic_launcher*" 2>nul
del /q "app\src\main\res\mipmap-xxxhdpi\ic_launcher*" 2>nul
rmdir /s /q "app\src\main\res\mipmap-anydpi-v26" 2>nul
echo Listo.

echo.
echo ========================================
echo   TODO LISTO - Icono configurado
echo ========================================
echo.
echo Ahora modifica el AndroidManifest.xml manualmente:
echo - android:icon="@drawable/logo"
echo - android:roundIcon="@drawable/logo"
echo.
pause