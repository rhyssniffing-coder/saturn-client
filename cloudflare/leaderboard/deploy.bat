@echo off
setlocal
cd /d "%~dp0"
title Saturn online
where node >nul 2>nul
if errorlevel 1 (
  echo Node.js is missing. Install the LTS version from https://nodejs.org, then start this file again.
  pause
  exit /b 1
)
echo Step 1 of 3: Mojang's public keys
node mojang-keys.mjs
echo.
echo Step 2 of 3: sign in to Cloudflare in the browser window that opens
call npx --yes wrangler@4 login
if errorlevel 1 goto failed
echo.
echo Step 3 of 3: putting the leaderboard and the configs online
echo If it asks for a workers.dev name, choose any name you like.
call npx --yes wrangler@4 deploy
if errorlevel 1 goto failed
echo.
echo Done. Copy the address above that ends in workers.dev and put it in leaderboard.txt.
pause
exit /b 0
:failed
echo.
echo That did not work. Read the message above, fix it and start this file again.
pause
exit /b 1
