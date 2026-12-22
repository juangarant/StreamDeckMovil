$ErrorActionPreference='Continue'; [Console]::OutputEncoding=[Text.Encoding]::UTF8
Add-Type @"
using System;using System.Text;using System.Runtime.InteropServices;
public static class K{
[DllImport("user32.dll",CharSet=CharSet.Unicode)]public static extern IntPtr LoadKeyboardLayoutW(string id,uint f);
[DllImport("user32.dll")]public static extern uint MapVirtualKeyExW(uint c,uint t,IntPtr l);
[DllImport("user32.dll",CharSet=CharSet.Unicode)]public static extern int ToUnicodeEx(uint vk,uint sc,byte[] st,StringBuilder b,int n,uint f,IntPtr l);
public static string Tr(int[] s,IntPtr l){var o="";for(int i=0;i<s.Length;i+=2){int m=s[i];uint sc=(uint)s[i+1];uint vk=sc==0x39?0x20:MapVirtualKeyExW(sc,3,l);var st=new byte[256];if((m&2)!=0)st[0x10]=0x80;if((m&0x40)!=0){st[0x11]=0x80;st[0x12]=0x80;}var b=new StringBuilder(8);int n=ToUnicodeEx(vk,sc,st,b,8,0,l);if(n>0)o+=b.ToString().Substring(0,n);else if(n<0&&i+2>=s.Length)o+=" (muerta "+b+")";}
var z=new StringBuilder(8);ToUnicodeEx(0x20,0x39,new byte[256],z,8,0,l);return o;}}
"@
$sc=@{0x1E=2;0x1F=3;0x20=4;0x21=5;0x22=6;0x23=7;0x24=8;0x25=9;0x26=10;0x27=11;0x2C=0x39;0x2D=12;0x2E=13;0x2F=0x1A;0x30=0x1B;0x31=0x2B;0x33=0x27;0x34=0x28;0x35=0x29;0x36=0x33;0x37=0x34;0x38=0x35;0x64=0x56}
$let='1E302E2012212223172425263231181910131F1416 2F112D152C'.Replace(' ',''); for($i=0;$i -lt 26;$i++){ $sc[4+$i]=[Convert]::ToInt32($let.Substring($i*2,2),16) }
$l=[K]::LoadKeyboardLayoutW('0000040A',1); $bad=0
$t=Get-Content -Raw -Encoding UTF8 $args[0] | ConvertFrom-Json
foreach($e in $t){ $s=@(); foreach($p in $e[1]){ $s+=[int]$p[0]; $s+=[int]$sc[[int]$p[1]] }; $r=[K]::Tr([int[]]$s,$l); if($r -cne $e[0]){ $bad++; "  «$($e[0])» sale «$r»" } }
"Windows 040A errores: $bad de $($t.Count)"
"Get-StartApps (ms, en proceso nuevo): " + (Measure-Command { powershell -NoProfile -NonInteractive -Command "Get-StartApps | ConvertTo-Json -Compress" | Out-Null }).TotalMilliseconds
"Apps: " + (Get-StartApps).Count; Get-StartApps | Select-Object -First 12 | Format-Table -Auto | Out-String -Width 150
Get-Process explorer -ErrorAction SilentlyContinue | Format-Table Id,SessionId | Out-String
Get-NetAdapter -IncludeHidden | Select-Object -First 12 Name,MacAddress,Status,InterfaceDescription | Format-Table -Auto | Out-String -Width 180
Get-CimInstance Win32_SoundDevice | Format-Table Name | Out-String
