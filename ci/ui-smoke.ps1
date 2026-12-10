# For a CI runner only: a stand-in server, then the tray driven as a person would (unlock, every CLI
# verb with its approval window, the vault window by its hotkey, lock, unlock, the tray menu), and a
# second start against a real HTTPS host. Run on the JVM under the tracing agent, then on the dll.
param([Parameter(Mandatory)][ValidateSet('jvm', 'native')][string]$Name)
$ErrorActionPreference = 'Stop'
if (-not $env:GITHUB_ACTIONS) { throw 'this script wipes bwgate''s home: CI runners only' }
$out = (New-Item -ItemType Directory -Force "build\smoke\$Name").FullName
$bwhome = "$env:USERPROFILE\leasegate\bwgate"
$pass = 'trial-master-password'
Add-Type -AssemblyName System.Windows.Forms, System.Drawing
Add-Type @'
using System; using System.Text; using System.Runtime.InteropServices;
public static class Win {
    delegate bool EnumProc(IntPtr h, IntPtr l);
    [DllImport("user32.dll")] static extern bool EnumWindows(EnumProc p, IntPtr l);
    [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern int GetClassName(IntPtr h, StringBuilder s, int n);
    [DllImport("user32.dll")] static extern bool PostMessage(IntPtr h, uint msg, IntPtr w, IntPtr l);
    // the tray icon's own callback, as Windows sends it for a right click at (x, y)
    public static void TrayMenu(int pid, int x, int y) {
        EnumWindows((h, l) => {
            uint p; GetWindowThreadProcessId(h, out p);
            if (p == pid) {
                var c = new StringBuilder(256); GetClassName(h, c, 256);
                var n = c.ToString();
                if (!n.StartsWith("Glass") && !n.Contains("IME")) PostMessage(h, 0x8001, (IntPtr)((y << 16) | x), (IntPtr)0x7B);
            }
            return true;
        }, IntPtr.Zero);
    }
}
'@
$shell = New-Object -ComObject WScript.Shell
$script:shots = 0
function Shot($label) {
    $b = [System.Windows.Forms.SystemInformation]::VirtualScreen
    $bmp = New-Object System.Drawing.Bitmap $b.Width, $b.Height
    [System.Drawing.Graphics]::FromImage($bmp).CopyFromScreen($b.Location, [System.Drawing.Point]::Empty, $b.Size)
    $script:shots++
    $bmp.Save(('{0}\{1:d2}-{2}.png' -f $out, $script:shots, $label))
}
function Keys($k, $wait = 2) { [System.Windows.Forms.SendKeys]::SendWait($k); Start-Sleep $wait }
function Front($k, $wait = 2) { $null = $shell.AppActivate($script:app.Id); Start-Sleep -Milliseconds 700; Keys $k $wait }

$java = (Get-Command java).Source
$cp = "target/classes;target/test-classes;$(Get-Content target/cp.txt)"
$script:n = 0
function Run($appArgs, $label) {
    if ($Name -eq 'jvm') {
        $exe = $java
        $all = @("-agentlib:native-image-agent=config-output-dir=build/agent/$label,config-write-period-secs=2", '--enable-native-access=ALL-UNNAMED', '-jar', 'target/bwgate.jar') + $appArgs
    } else {
        $exe = "$PWD\target\jr\release\bwgate.exe"
        $all = @("-Xjr:native.path=$PWD\build\native\bwgate.dll") + $appArgs
    }
    $start = @{ FilePath = $exe; PassThru = $true; RedirectStandardOutput = "$out\$label.out"; RedirectStandardError = "$out\$label.err" }
    $start.ArgumentList = $all
    $p = Start-Process @start
    $null = $p.Handle   # or ExitCode is lost
    $p
}
# One CLI verb. -Window: an approval window is expected and approved with F2. -Retype: then the passphrase.
function Bw([string[]]$verb, [switch]$Retype, [int]$exit = 0) {
    $script:n++
    $label = 'cli{0:d2}-{1}' -f $script:n, $verb[0]
    $p = Run $verb $label
    for ($i = 0; $i -lt 6 -and -not $p.WaitForExit(6000); $i++) {
        Shot $label
        Front '{F2}' 3
        if ($Retype -and -not $p.HasExited) { Keys "$pass{ENTER}" 3 }
    }
    if (-not $p.WaitForExit(40000)) { Shot "$label-stuck"; $p.Kill(); Get-Content "$out\$label.err"; throw "$label did not end" }
    $text = "$(Get-Content "$out\$label.out" -Raw)"
    Write-Host "== $($verb -join ' ') -> $($p.ExitCode)`n$text"
    if ($p.ExitCode -ne $exit) { Get-Content "$out\$label.err"; throw "$label ended $($p.ExitCode), not $exit" }
    $text
}
function Expect($text, $pattern, $what) { if ("$text" -notmatch $pattern) { throw "$what`: no '$pattern' in: $text" } else { Write-Host "ok - $what" } }

Remove-Item -Recurse -Force $bwhome -ErrorAction SilentlyContinue
$server = Start-Process $java -ArgumentList '-cp', "`"$cp`"", 'leasegate.bwgate.StandInServer', '8087' -PassThru -RedirectStandardOutput "$out\server.txt" -RedirectStandardError "$out\server-err.txt"
$script:app = $null
try {
    Start-Sleep 8
    $script:app = Run @() 'tray'
    Start-Sleep 14; Shot 'unlock'
    Front "$pass{ENTER}" 10; Shot 'unlocked'
    Expect (Get-Content "$bwhome\bwgate.log" -Raw) 'started and logged in' 'unlocked with the master password'

    Expect (Bw 'status') '"items"\s*:\s*3' 'status'
    Expect (Bw 'generate', '30') '\S{30}' 'generate'
    Expect (Bw 'list') 'Work/GitHub' 'list'
    Expect (Bw 'get', 'GitHub', 'username') 'alice@example\.org' 'get a plain field'
    Expect (Bw 'get', 'GitHub', 'password', '--show') 'correct-Horse-7' 'get a secret with --show'
    Expect (Bw 'get', 'GitHub') 'hidden' 'get an item, secrets hidden'
    $null = Bw 'clip', 'Mail'
    Expect (Bw 'exec', '--env', 'X=GitHub:password', '--', 'cmd', '/c', 'echo', '%X%') 'correct-Horse-7' 'exec'
    Expect (Bw 'collections') 'Shared' 'collections (organisation key through RSA)'
    $null = Bw 'create', 'Fresh', 'Made', 'username=bob', '--generate=20'
    $null = Bw 'create', '-', 'Teamitem', 'username=carol', '--collection', 'Team/Shared'
    $null = Bw 'edit', 'GitHub', 'username=alice2'
    Expect (Bw 'get', 'GitHub', 'username') 'alice2' 'edit took'
    Expect (Bw 'list') 'Teamitem.*organisation Team' 'the organisation item is listed'
    $null = Bw 'trash', 'Old' -Retype

    Keys '^%b' 5; Shot 'vault'
    Keys 'Mail' 2; Shot 'vault-search'
    Set-Clipboard 'before'
    Keys '{F3}'; Expect (Get-Clipboard) 'alice@example\.org' 'vault window copies the username'
    Keys '{F4}'; Expect (Get-Clipboard) 'm4il-Secret' 'vault window copies the password'
    Keys '{F5}'; Expect (Get-Clipboard) '^\d{6}$' 'vault window copies the code'
    Keys '{F11}' 3; Shot 'vault-max'
    Keys '{F7}' 3; Shot 'vault-sync'
    Keys '{F8}' 4; Shot 'locked'
    Expect (Get-Content "$bwhome\bwgate.log" -Raw) 'locked: locked from the vault window' 'lock'
    Keys '^%b' 6; Shot 'unlock-again'
    Keys "$pass{ENTER}" 8; Shot 'vault-again'
    Keys '{ESC}' 1; Keys '{ESC}' 8
    Expect (Bw 'status') '"locked"\s*:\s*false' 'unlocked again'

    [Win]::TrayMenu($script:app.Id, 700, 500); Start-Sleep 4; Shot 'tray-menu'
    Keys '{ESC}' 2
    if ($script:app.HasExited) { throw 'the tray ended by itself' }
    Stop-Process -Id $script:app.Id -Force

    # TLS: the same login against a real HTTPS host that is no Bitwarden server must get an HTTP answer
    Remove-Item "$bwhome\bwgate.log"
    Set-Content "$bwhome\settings.toml" "server = 'https://example.com'`nemail = 'trial@example.org'"
    $script:app = Run @() 'https'
    Start-Sleep 14
    Front "$pass{ENTER}" 10; Shot 'https'
    Expect (Get-Content "$bwhome\bwgate.log" -Raw) 'login refused: (prelogin: HTTP|unreadable JSON)' 'HTTPS reaches a server'
} finally {
    Shot 'end'
    if ($script:app -and -not $script:app.HasExited) { Stop-Process -Id $script:app.Id -Force }
    if (-not $server.HasExited) { Stop-Process -Id $server.Id -Force }
    Get-Content "$bwhome\bwgate.log" -ErrorAction SilentlyContinue
    Get-ChildItem $out -Filter *.err | Where-Object Length -gt 0 | ForEach-Object { "--- $($_.Name)"; Get-Content $_ -TotalCount 40 }
}
$bad = Get-ChildItem $out -Include *.err, server-err.txt -Recurse | Select-String 'Unsupported\w*Error|Exception|Missing\w*RegistrationError|NoSuchMethodError|ClassNotFound|UnsatisfiedLinkError'
if ($bad) { $bad | Select-Object -First 20; throw 'errors on stderr' }
