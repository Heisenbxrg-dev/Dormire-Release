@echo off
rem Dormire per Windows: avvia la finestra desktop (serve un JDK 17 o piu' recente e Google Chrome o Edge).
cd /d "%~dp0"
call gradlew.bat :desktop:run -Pdesktop %*
