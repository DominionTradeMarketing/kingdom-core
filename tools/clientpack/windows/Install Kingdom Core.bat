@echo off
title Kingdom Core installer
echo Setting up Kingdom Core for the Minecraft Launcher...
powershell -NoProfile -ExecutionPolicy Bypass -Command "[Net.ServicePointManager]::SecurityProtocol='Tls12'; & ([scriptblock]::Create((Invoke-WebRequest -UseBasicParsing 'https://raw.githubusercontent.com/DominionTradeMarketing/kingdom-core/pack/install.ps1').Content))"
echo.
pause
