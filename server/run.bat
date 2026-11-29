@echo off
setlocal
set "BASKET_ROOT=%~dp0..\..\.."
set "PYTHON_EXE=%~dp0.venv\Scripts\python.exe"

if not exist "%PYTHON_EXE%" (
    set "PYTHON_EXE=%BASKET_ROOT%\.venv\Scripts\python.exe"
)
if not exist "%PYTHON_EXE%" (
    set "PYTHON_EXE=python"
)

echo Starting Lemon Desktop API Server on 127.0.0.6:10000...
cd /d "%~dp0"
"%PYTHON_EXE%" run.py --host 127.0.0.6 --port 10000 %*
