# Synthetic QA assets only; no user photos or credentials.
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$loopiRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
$loopiFixtureDir = Join-Path $loopiRoot '.freebuff'
[IO.Directory]::CreateDirectory($loopiFixtureDir) | Out-Null
foreach ($loopiSpec in @(@{Name='small'; Edge=640}, @{Name='max'; Edge=1600})) {
    $loopiBitmap = New-Object Drawing.Bitmap($loopiSpec.Edge, $loopiSpec.Edge)
    $loopiGraphics = [Drawing.Graphics]::FromImage($loopiBitmap)
    try {
        $loopiGraphics.Clear([Drawing.Color]::FromArgb(232,245,233))
        $loopiBrush = New-Object Drawing.SolidBrush([Drawing.Color]::FromArgb(46,125,50))
        try {
            $loopiGraphics.FillEllipse($loopiBrush, 40, 40, ($loopiSpec.Edge-80), ($loopiSpec.Edge-80))
            $loopiGraphics.FillRectangle([Drawing.Brushes]::White, 150, 100, 75, ($loopiSpec.Edge-200))
        } finally { $loopiBrush.Dispose() }
        $loopiBitmap.Save((Join-Path $loopiFixtureDir ('cloudinary-' + $loopiSpec.Name + '.jpg')), [Drawing.Imaging.ImageFormat]::Jpeg)
    } finally { $loopiGraphics.Dispose(); $loopiBitmap.Dispose() }
}
# COM segments produce a valid JPEG at exactly 2MiB with a 1600px edge.
$loopiMaxPath = Join-Path $loopiFixtureDir 'cloudinary-max.jpg'
$loopiOriginal = [IO.File]::ReadAllBytes($loopiMaxPath)
$loopiStream = New-Object IO.MemoryStream
try {
    $loopiStream.Write($loopiOriginal, 0, 2)
    $loopiRemaining = 2097152 - $loopiOriginal.Length
    while ($loopiRemaining -gt 0) {
        $loopiSegment = [Math]::Min(65537, $loopiRemaining)
        if (($loopiRemaining - $loopiSegment) -gt 0 -and ($loopiRemaining - $loopiSegment) -lt 4) { $loopiSegment -= 4 }
        if ($loopiSegment -lt 4) { throw 'JPEG padding segment is too small.' }
        $loopiLength = $loopiSegment - 2
        $loopiStream.WriteByte(255); $loopiStream.WriteByte(254)
        $loopiStream.WriteByte([byte]($loopiLength -shr 8)); $loopiStream.WriteByte([byte]($loopiLength -band 255))
        $loopiPadding = New-Object byte[] ($loopiSegment - 4)
        $loopiStream.Write($loopiPadding, 0, $loopiPadding.Length)
        $loopiRemaining -= $loopiSegment
    }
    $loopiStream.Write($loopiOriginal, 2, ($loopiOriginal.Length - 2))
    [IO.File]::WriteAllBytes($loopiMaxPath, $loopiStream.ToArray())
} finally { $loopiStream.Dispose() }
Get-Item (Join-Path $loopiFixtureDir 'cloudinary-small.jpg'), $loopiMaxPath | Select-Object Name,Length
