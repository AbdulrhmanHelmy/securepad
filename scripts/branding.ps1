$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing
$project = Split-Path -Parent $PSScriptRoot

function New-MarkImage([int]$size, [bool]$document) {
    $image = [Drawing.Bitmap]::new($size, $size)
    $graphics = [Drawing.Graphics]::FromImage($image)
    $graphics.SmoothingMode = [Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $graphics.ScaleTransform($size / 96.0, $size / 96.0)
    $background = [Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml($(if ($document) { '#3156a4' } else { '#a6c1ff' })))
    $ink = [Drawing.Pen]::new([Drawing.ColorTranslator]::FromHtml($(if ($document) { '#ffffff' } else { '#172747' })), 3.5)
    $ink.StartCap = $ink.EndCap = [Drawing.Drawing2D.LineCap]::Round
    $ink.LineJoin = [Drawing.Drawing2D.LineJoin]::Round
    $outline = [Drawing.Drawing2D.GraphicsPath]::new()
    if ($document) {
        $outline.AddPolygon([Drawing.Point[]]@([Drawing.Point]::new(19,9),[Drawing.Point]::new(58,9),[Drawing.Point]::new(77,28),[Drawing.Point]::new(77,87),[Drawing.Point]::new(19,87)))
        $graphics.FillPath($background, $outline)
        $fold = [Drawing.SolidBrush]::new([Drawing.ColorTranslator]::FromHtml('#a6c1ff'))
        $graphics.FillPolygon($fold,[Drawing.Point[]]@([Drawing.Point]::new(58,9),[Drawing.Point]::new(58,28),[Drawing.Point]::new(77,28)))
        $fold.Dispose()
        $graphics.DrawLine($ink,31,46,64,46)
        $graphics.DrawLine($ink,31,57,57,57)
        $graphics.DrawLine($ink,31,68,48,68)
    } else {
        $outline.AddArc(2,2,46,46,180,90)
        $outline.AddArc(48,2,46,46,270,90)
        $outline.AddArc(48,48,46,46,0,90)
        $outline.AddArc(2,48,46,46,90,90)
        $outline.CloseFigure()
        $graphics.FillPath($background, $outline)
        $graphics.DrawPolygon($ink,[Drawing.Point[]]@([Drawing.Point]::new(30,23),[Drawing.Point]::new(56,23),[Drawing.Point]::new(68,35),[Drawing.Point]::new(68,73),[Drawing.Point]::new(30,73)))
        $graphics.DrawLine($ink,56,23,56,35)
        $graphics.DrawLine($ink,56,35,68,35)
        $graphics.DrawLine($ink,38,44,60,44)
        $graphics.DrawLine($ink,38,53,56,53)
        $graphics.DrawLine($ink,38,62,50,62)
    }
    $outline.Dispose()
    $ink.Dispose()
    $background.Dispose()
    $graphics.Dispose()
    return $image
}

function Write-Icon([string]$path, [bool]$document) {
    $sizes = @(16, 24, 32, 48, 64, 128, 256)
    $images = foreach ($size in $sizes) {
        $image = New-MarkImage $size $document
        $buffer = [IO.MemoryStream]::new()
        $image.Save($buffer, [Drawing.Imaging.ImageFormat]::Png)
        [pscustomobject]@{ Size = $size; Bytes = $buffer.ToArray() }
        $buffer.Dispose()
        $image.Dispose()
    }
    $writer = [IO.BinaryWriter]::new([IO.File]::Create($path))
    try {
        $writer.Write([uint16]0)
        $writer.Write([uint16]1)
        $writer.Write([uint16]$sizes.Count)
        $offset = 6 + 16 * $sizes.Count
        foreach ($image in $images) {
            $dimension = [byte]($image.Size % 256)
            $writer.Write($dimension)
            $writer.Write($dimension)
            $writer.Write([uint16]0)
            $writer.Write([uint16]1)
            $writer.Write([uint16]32)
            $writer.Write([uint32]$image.Bytes.Length)
            $writer.Write([uint32]$offset)
            $offset += $image.Bytes.Length
        }
        foreach ($image in $images) {
            $writer.Write([byte[]]$image.Bytes)
        }
    } finally {
        $writer.Dispose()
    }
}

Write-Icon (Join-Path $project 'assets/branding/SecurePad.ico') $false
Write-Icon (Join-Path $project 'assets/branding/SecurePadDocument.ico') $true
$application = New-MarkImage 128 $false
$application.Save((Join-Path $project 'src/main/resources/app.png'), [Drawing.Imaging.ImageFormat]::Png)
$application.Dispose()
