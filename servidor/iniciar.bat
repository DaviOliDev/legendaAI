@echo off
cd /d %~dp0
if not exist .venv py -m venv .venv
.venv\Scripts\pip install -r requirements.txt || goto :fim
ipconfig | findstr IPv4
.venv\Scripts\python -m uvicorn server:app --host 0.0.0.0 --port 8765
:fim
pause
