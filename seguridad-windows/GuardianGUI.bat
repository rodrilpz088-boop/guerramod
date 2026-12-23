@echo off
rem Guardian de Seguridad para Windows - interfaz grafica
rem La propia interfaz pide permisos de administrador al abrirse.
start "" powershell.exe -NoProfile -ExecutionPolicy Bypass -STA -WindowStyle Hidden -File "%~dp0GuardianGUI.ps1"
