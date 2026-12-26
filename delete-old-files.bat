@echo off
cd /d "%~dp0"
del /q android\app\src\main\java\com\bat\v2\core\Failover.kt
del /q windows\Core\Failover.cs
del "%~f0"
