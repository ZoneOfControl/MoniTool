@echo off
chcp 65001 >nul
cd /d "%~dp0"
python -c "import psutil" 2>nul || python -m pip install psutil
python -u server.py %*
pause
