@echo off
rem UCI launcher for Windows GUIs (Arena, Cute Chess, BanksiaGUI, En Croissant...).
cd /d "%~dp0"
python -m trick_engine.uci %*
