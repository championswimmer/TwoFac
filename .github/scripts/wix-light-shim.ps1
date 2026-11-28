# jpackage invokes WiX light.exe, whose ICE validation fails on GitHub runners (exit 216).
# Replace light.exe with a shim that forwards to the real one with -sval (skip validation).
$ErrorActionPreference = 'Stop'
$bin = (Get-ChildItem "C:\Program Files (x86)\WiX Toolset*\bin\light.exe" | Select-Object -First 1).DirectoryName
Move-Item "$bin\light.exe" "$bin\light-real.exe" -Force
$src = @'
using System; using System.Diagnostics; using System.IO; using System.Text;
class Shim {
  static int Main(string[] a) {
    var sb = new StringBuilder("-sval");
    foreach (var s in a) sb.Append(" \"").Append(s.Replace("\"", "\\\"")).Append("\"");
    var dir = Path.GetDirectoryName(System.Reflection.Assembly.GetExecutingAssembly().Location);
    var psi = new ProcessStartInfo(Path.Combine(dir, "light-real.exe"), sb.ToString()) { UseShellExecute = false, RedirectStandardOutput = true, RedirectStandardError = true };
    var p = Process.Start(psi);
    string o = p.StandardOutput.ReadToEnd(), e = p.StandardError.ReadToEnd();
    p.WaitForExit();
    File.AppendAllText(Path.Combine(Environment.GetEnvironmentVariable("RUNNER_TEMP") ?? Path.GetTempPath(), "light-shim.log"), "ARGS: " + sb + "\nEXIT: " + p.ExitCode + "\n" + o + e + "\n");
    Console.Out.Write(o); Console.Error.Write(e);
    return p.ExitCode;
  }
}
'@
Set-Content "$env:RUNNER_TEMP\shim.cs" $src
& "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319\csc.exe" /nologo /out:"$bin\light.exe" "$env:RUNNER_TEMP\shim.cs"
if ($LASTEXITCODE -ne 0) { throw "csc failed" }
Write-Host "light.exe shim installed in $bin"
