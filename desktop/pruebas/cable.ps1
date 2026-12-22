# ¿Reconoce la app la red del cable, y solo esa? Se usa la tarjeta de red virtual de la máquina de pruebas.
param($App)
[Console]::OutputEncoding = [Text.Encoding]::UTF8
$script:bad = 0
function Ver($que, $espera) { $f = New-TemporaryFile; Start-Process -FilePath $App -ArgumentList '--red' -Wait -RedirectStandardOutput $f; $got = (Get-Content $f -Encoding UTF8 | Select-Object -First 1); if ($got -eq $espera) { "  OK  $que  [$got]" } else { "  MAL $que : sale '$got', se esperaba '$espera'"; Get-Content $f -Encoding UTF8; $script:bad = 1 } }
Ver 'sin movil' 'cable: None'
$n = (Get-NetAdapter | Where-Object InterfaceDescription -like 'Hyper-V Virtual Ethernet*' | Select-Object -First 1).Name
if (-not $n) { 'Sin tarjeta virtual: no se puede probar aqui'; exit $script:bad }
New-NetIPAddress -InterfaceAlias $n -IPAddress 192.168.77.2 -PrefixLength 24 | Out-Null; Start-Sleep 5
Ver 'otra red con la misma direccion (no es el movil)' 'cable: None'
# La app ve la tarjeta con su direccion fisica y su direccion de red (es lo que compara).
$mac = (Get-NetAdapter -Name $n).MacAddress.Replace('-', ':').ToLower(); $f = New-TemporaryFile
Start-Process -FilePath $App -ArgumentList '--red' -Wait -RedirectStandardOutput $f
if ((Get-Content $f -Encoding UTF8) -contains "$mac 192.168.77.2") { "  OK  lee bien las tarjetas de red  [$mac 192.168.77.2]" } else { '  MAL no lee bien las tarjetas'; Get-Content $f -Encoding UTF8; $bad = 1 }
Set-NetAdapter -Name $n -MacAddress '02-5D-4D-00-00-02' -Confirm:$false; Start-Sleep 6
"  tarjeta: " + (Get-NetAdapter -Name $n).MacAddress
if ((Get-NetAdapter -Name $n).MacAddress -eq '02-5D-4D-00-00-02') { Ver 'con el movil' 'cable: Some(192.168.77.2)' } else { '  esta maquina no deja cambiar la direccion de la tarjeta' }
exit $script:bad
