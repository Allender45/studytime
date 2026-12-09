@echo off
setlocal
rem Сборка StudyTime для Windows одной командой: build.bat
rem Требуется только Windows — компилятор встроен в .NET Framework 4.x.

set CSC=C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe

"%CSC%" /nologo /target:winexe /platform:anycpu /optimize+ /out:StudyTimeWin.exe ^
  /reference:System.dll /reference:System.Core.dll /reference:System.Drawing.dll ^
  /reference:System.Windows.Forms.dll /reference:System.Web.Extensions.dll ^
  src\Blocker.cs src\Config.cs src\MainForm.cs src\ParentForm.cs src\PinForm.cs ^
  src\Program.cs src\SyncManager.cs src\TaskEngine.cs src\TaskForm.cs

if errorlevel 1 (
  echo BUILD_FAILED
  exit /b 1
)
echo BUILD_OK StudyTimeWin.exe
