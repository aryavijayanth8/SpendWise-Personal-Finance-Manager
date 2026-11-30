@echo off
setlocal
python "%LOCALAPPDATA%\SpendWise\start-app.py"
if errorlevel 1 pause
