<#
    Builds A7R3Probe.apk without Gradle:
      aapt2 compile -> aapt2 link -> javac -> d8 -> zip dex -> zipalign -> apksigner

    Usage:
      pwsh -File build.ps1
#>
$ErrorActionPreference = "Stop"

$JDK = "C:\Program Files\Eclipse Adoptium\jdk-17.0.21.10002-hotspot"
$SDK = "D:\android-sdk"
$BT  = "$SDK\build-tools\34.0.0"
$JAR = "$SDK\platforms\android-34\android.jar"

if (-not (Test-Path $JAR)) { throw "android.jar not found: $JAR" }
if (-not (Test-Path "$BT\aapt2.exe")) { throw "build-tools missing: $BT" }

$env:JAVA_HOME = $JDK
$SRC = $PSScriptRoot
$OUT = Join-Path $SRC "out"


Remove-Item $OUT -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path "$OUT\classes", "$OUT\dex", "$OUT\gen" | Out-Null


Write-Host "[1/7] aapt2 compile"
& "$BT\aapt2.exe" compile --dir "$SRC\res" -o "$OUT\compiled.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

Write-Host "[2/7] aapt2 link"
& "$BT\aapt2.exe" link `
    -o "$OUT\base.apk" `
    -I $JAR `
    --manifest "$SRC\AndroidManifest.xml" `
    -R "$OUT\compiled.zip" `
    --java "$OUT\gen" `
    --auto-add-overlay
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "[3/7] javac"
$srcs = @(Get-ChildItem "$SRC\java" -Recurse -Filter *.java | ForEach-Object { $_.FullName })
$srcs += @(Get-ChildItem "$OUT\gen" -Recurse -Filter *.java -ErrorAction SilentlyContinue | ForEach-Object { $_.FullName })
& "$JDK\bin\javac.exe" -source 8 -target 8 -encoding UTF-8 -nowarn `
    -classpath $JAR -d "$OUT\classes" $srcs
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host "[4/7] d8"
$classes = @(Get-ChildItem "$OUT\classes" -Recurse -Filter *.class | ForEach-Object { $_.FullName })
& "$BT\d8.bat" --lib $JAR --min-api 21 --output "$OUT\dex" $classes
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "[5/7] pack classes.dex + assets"
Copy-Item "$OUT\base.apk" "$OUT\unaligned.apk" -Force
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open("$OUT\unaligned.apk", "Update")
# aapt2 on Windows can store assets with backslashes; Android AssetManager
# expects forward slashes.  Re-pack every asset with a normalized zip name.
foreach ($e in @($zip.Entries | Where-Object { $_.FullName -like "assets*" })) {
    $e.Delete()
}
$assetRoot = Join-Path $SRC "assets"
if (Test-Path $assetRoot) {
    Get-ChildItem $assetRoot -Recurse -File | ForEach-Object {
        $rel = $_.FullName.Substring($assetRoot.Length + 1).Replace('\', '/')
        [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
            $zip, $_.FullName, "assets/$rel",
            [System.IO.Compression.CompressionLevel]::Optimal)
    }
}
foreach ($e in @($zip.Entries | Where-Object { $_.FullName -like "lib/*" })) {
    $e.Delete()
}
$libRoot = Join-Path $OUT "lib"
if (Test-Path $libRoot) {
    Get-ChildItem $libRoot -Recurse -File | ForEach-Object {
        $rel = $_.FullName.Substring($libRoot.Length + 1).Replace('\', '/')
        [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
            $zip, $_.FullName, "lib/$rel",
            [System.IO.Compression.CompressionLevel]::Optimal)
    }
}
$entry = $zip.GetEntry("classes.dex")
if ($entry) { $entry.Delete() }
[void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
    $zip, "$OUT\dex\classes.dex", "classes.dex", [System.IO.Compression.CompressionLevel]::Optimal)
$zip.Dispose()

Write-Host "[6/7] zipalign"
& "$BT\zipalign.exe" -f 4 "$OUT\unaligned.apk" "$OUT\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

Write-Host "[7/7] sign"
$KS = Join-Path $SRC "debug.keystore"
if (-not (Test-Path $KS)) {
    & "$JDK\bin\keytool.exe" -genkeypair -keystore $KS -alias a7r3 `
        -keyalg RSA -keysize 2048 -validity 10000 `
        -storepass android -keypass android `
        -dname "CN=A7R3 Probe, O=DIY, C=CN" 2>&1 | Out-Null
}
& "$BT\apksigner.bat" sign `
    --ks $KS --ks-pass pass:android --key-pass pass:android `
    --out "$OUT\A7R3Probe.apk" "$OUT\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed" }

& "$BT\apksigner.bat" verify "$OUT\A7R3Probe.apk"

$apk = Get-Item "$OUT\A7R3Probe.apk"
Write-Host ""
Write-Host ("OK  " + $apk.FullName + "  " + [math]::Round($apk.Length / 1KB, 1) + " KB")
