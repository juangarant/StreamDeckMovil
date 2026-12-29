# Deja un Windows 11 recién instalado como el de cualquiera: sin la pantalla de «Elige la privacidad de tu dispositivo» (ocupa todo y no deja ver
# el escritorio) y con una salida de sonido, que las máquinas de prueba no tienen.   windows11.ps1 [-Sonido]
param([switch]$Sonido)
$ErrorActionPreference = 'Continue'
"$((Get-CimInstance Win32_OperatingSystem).Caption) · $env:PROCESSOR_ARCHITECTURE"
Add-Type -Namespace P -Name V -MemberDefinition '[DllImport("user32.dll", CharSet=CharSet.Unicode)] public static extern IntPtr FindWindow(string c, IntPtr t);'
function barra { [P.V]::FindWindow('Shell_TrayWnd', [IntPtr]::Zero) -ne [IntPtr]::Zero }
function mios { $s = (Get-Process -Id $PID).SessionId; (Get-Process | Where-Object SessionId -eq $s | Sort-Object ProcessName | ForEach-Object { $_.ProcessName + $(if ($_.MainWindowTitle) { " «$($_.MainWindowTitle)»" }) }) -join ', ' }
"antes: barra de tareas $(barra); $(mios)"
foreach ($k in 'HKLM\SOFTWARE\Policies\Microsoft\Windows\OOBE', 'HKCU\SOFTWARE\Policies\Microsoft\Windows\OOBE') { reg add $k /v DisablePrivacyExperience /t REG_DWORD /d 1 /f | Out-Null }
reg add HKCU\Software\Microsoft\Windows\CurrentVersion\UserProfileEngagement /v ScoobeSystemSettingEnabled /t REG_DWORD /d 0 /f | Out-Null
reg add HKCU\Software\Microsoft\Windows\CurrentVersion\Privacy /v PrivacyConsentStatus /t REG_DWORD /d 1 /f | Out-Null
# Al minuto de empezar la sesión, Windows abre los programas de arranque: SDM, si se acaba de instalar, se abriría otra vez en mitad de la prueba. Que lo haga ya.
foreach ($n in 'StartupDelayInMSec', 'WaitForIdleState') { reg add HKCU\Software\Microsoft\Windows\CurrentVersion\Explorer\Serialize /v $n /t REG_DWORD /d 0 /f | Out-Null }
# Ventanas que estas máquinas abren solas, y se llevan el teclado en mitad de una prueba: la de actualizar WSL (cada vez que arranca el
# Explorador: que en su lugar no se abra nada), la del archivo de paginación y la de OneDrive, que se instala solo la primera vez.
reg add 'HKLM\SOFTWARE\Microsoft\Windows NT\CurrentVersion\Image File Execution Options\wsl.exe' /v Debugger /t REG_SZ /d "$env:windir\System32\systray.exe" /f | Out-Null
reg delete HKCU\Software\Microsoft\Windows\CurrentVersion\Run /v OneDriveSetup /f 2>&1 | Out-Null
foreach ($n in 'WWAHost', 'UserOOBEBroker', 'CloudExperienceHost', 'CloudExperienceHostBroker', 'WebExperienceHostApp', 'msoobe', 'FirstLogonAnim', 'oobenetworkconnectionflow', 'wsl', 'SystemPropertiesPerformance', 'OneDriveSetup', 'OneDrive') { Stop-Process -Name $n -Force -ErrorAction Ignore }
Start-Sleep 2; if (-not (barra)) { Stop-Process -Name explorer -Force -ErrorAction Ignore; Start-Sleep 3; if (-not (Get-Process explorer -ErrorAction Ignore)) { Start-Process explorer } }
for ($i = 0; $i -lt 40 -and -not (barra); $i++) { Start-Sleep 0.5 }; Start-Sleep 3
"después: barra de tareas $(barra); $(mios)"
if ($Sonido) {
  $t = Join-Path $env:TEMP 'vbcable'; New-Item $t -ItemType Directory -Force | Out-Null
  # Es de otra web, que a veces no contesta: se insiste unos minutos.
  for ($i = 1; $i -le 10; $i++) { curl.exe -fsSL --connect-timeout 20 --max-time 120 -o "$t.zip" https://download.vb-audio.com/Download_CABLE/VBCABLE_Driver_Pack45.zip; if ($LASTEXITCODE -eq 0) { break }; "la salida de sonido no se ha podido descargar (intento $i, código $LASTEXITCODE)"; Start-Sleep (4 * $i) }
  Expand-Archive "$t.zip" $t -Force
  $s = Get-ChildItem $t\*.sys | Where-Object Name -like '*arm*' | Select-Object -First 1
  if ($s) { $c = (Get-AuthenticodeSignature $s.FullName).SignerCertificate; $st = New-Object Security.Cryptography.X509Certificates.X509Store 'TrustedPublisher', 'LocalMachine'; $st.Open('ReadWrite'); $st.Add($c); $st.Close() }
  Start-Service audiosrv; Start-Process -Wait -FilePath "$t\VBCABLE_Setup_x64.exe" -ArgumentList '-i', '-h' -WorkingDirectory $t; Start-Sleep 5
  Get-CimInstance Win32_SoundDevice | Format-Table Name, Status
}
exit 0
