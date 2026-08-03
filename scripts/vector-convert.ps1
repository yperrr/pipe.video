<#
.SYNOPSIS
    Converts an Android VectorDrawable (res/drawable/*.xml) to a plain SVG, and
    back again. The direction is inferred from the input file extension.

.DESCRIPTION
    Handy to edit an icon in Illustrator / Figma / Inkscape and drop it back into
    the app without going through Android Studio's Vector Asset wizard.

    Supported on both sides: <path> geometry, fill colour / alpha / rule, stroke
    colour / width / alpha / cap / join, and <group> transforms (XML -> SVG only).
    Anything else (gradients, clip-paths, <rect>/<circle>/<text>, ...) is reported
    and skipped, so flatten those to paths in your editor first.

.PARAMETER Path
    Input file: *.xml (VectorDrawable) or *.svg.

.PARAMETER OutFile
    Output file. Defaults to the input path with the extension swapped.

.PARAMETER SizeDp
    XML output only: android:width / android:height, in dp. Default 96.

.PARAMETER Force
    Overwrite the output file if it already exists.

.PARAMETER Preview
    Also rasterise the generated file to a PNG, so you can eyeball the result.
    Rendering goes through headless Edge/Chrome; a generated VectorDrawable is
    converted back to SVG first, which doubles as a round-trip check.

.PARAMETER PreviewOut
    Where to write that PNG. Defaults to "<generated>_preview.png", except when
    the generated file lives under res/ — a stray PNG there would be compiled in
    as a drawable, so it is written next to the input file instead.

.PARAMETER PreviewSize
    Pixel size of the square preview. Default 1024.

.EXAMPLE
    .\scripts\vector-convert.ps1 app\src\main\res\drawable\logo_pipe_video.xml -OutFile docs\branding\logo_pipe_video.svg

.EXAMPLE
    .\scripts\vector-convert.ps1 docs\branding\logo_pipe_video.svg -OutFile app\src\main\res\drawable\logo_pipe_video.xml -SizeDp 96 -Force
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory, Position = 0)][string]$Path,
    [string]$OutFile,
    [double]$SizeDp = 96,
    [switch]$Force,
    [switch]$Preview,
    [string]$PreviewOut,
    [int]$PreviewSize = 1024
)

$ErrorActionPreference = 'Stop'
$ANDROID_NS = 'http://schemas.android.com/apk/res/android'
$SVG_NS = 'http://www.w3.org/2000/svg'
$inv = [Globalization.CultureInfo]::InvariantCulture

function Info($msg) { Write-Host "==> $msg" -ForegroundColor Cyan }
function Ok($msg) { Write-Host "  ok $msg" -ForegroundColor Green }
function Warn($msg) { Write-Host "  .. $msg" -ForegroundColor Yellow }
function Fail($msg) { Write-Host "  !! $msg" -ForegroundColor Red; exit 1 }

function Get-Num($text, $fallback) {
    if ([string]::IsNullOrWhiteSpace($text)) { return $fallback }
    $m = [regex]::Match($text, '-?\d+(\.\d+)?([eE][-+]?\d+)?')
    if (-not $m.Success) { return $fallback }
    return [double]::Parse($m.Value, $inv)
}

function Format-Num([double]$value) {
    $s = $value.ToString('0.######', $inv)
    if ($s -eq '-0') { return '0' }
    return $s
}

function Get-AndroidAttr($node, $name) {
    $v = $node.GetAttribute($name, $ANDROID_NS)
    if ([string]::IsNullOrEmpty($v)) { return $null }
    return $v
}

# --- Colours -----------------------------------------------------------------
# Android accepts #RGB / #ARGB / #RRGGBB / #AARRGGBB plus resource references.
# Returns a hashtable @{ Color = '#rrggbb' | 'none'; Alpha = 0..1 | $null }.
function Convert-AndroidColor($value) {
    if ([string]::IsNullOrWhiteSpace($value)) { return $null }
    $v = $value.Trim()
    if ($v.StartsWith('@') -or $v.StartsWith('?')) {
        Warn "Theme/resource colour '$v' has no SVG equivalent -> exported as black."
        return @{ Color = '#000000'; Alpha = $null }
    }
    if (-not $v.StartsWith('#')) { return @{ Color = $v; Alpha = $null } }
    $hex = $v.Substring(1)
    $dbl = { param($c) "$c" * 2 }
    switch ($hex.Length) {
        3 { return @{ Color = '#' + (& $dbl $hex[0]) + (& $dbl $hex[1]) + (& $dbl $hex[2]); Alpha = $null } }
        4 {
            $a = [Convert]::ToInt32((& $dbl $hex[0]), 16) / 255.0
            return @{ Color = '#' + (& $dbl $hex[1]) + (& $dbl $hex[2]) + (& $dbl $hex[3]); Alpha = $a }
        }
        6 { return @{ Color = '#' + $hex.ToLowerInvariant(); Alpha = $null } }
        8 {
            $a = [Convert]::ToInt32($hex.Substring(0, 2), 16) / 255.0
            return @{ Color = '#' + $hex.Substring(2).ToLowerInvariant(); Alpha = $a }
        }
        default { Warn "Unrecognised colour '$v' -> kept as-is."; return @{ Color = $v; Alpha = $null } }
    }
}

function Convert-SvgColor($value) {
    if ([string]::IsNullOrWhiteSpace($value)) { return $null }
    $v = $value.Trim().ToLowerInvariant()
    if ($v -eq 'none' -or $v -eq 'transparent') { return 'none' }
    if ($v -eq 'currentcolor') { Warn "'currentColor' -> exported as black (use android:tint if you need theming)."; return '#000000' }
    if ($v.StartsWith('#')) {
        $hex = $v.Substring(1)
        if ($hex.Length -eq 3) { return '#' + ("$($hex[0])" * 2) + ("$($hex[1])" * 2) + ("$($hex[2])" * 2) }
        if ($hex.Length -eq 6) { return '#' + $hex }
        Warn "Unrecognised colour '$value' -> kept as-is."
        return $value
    }
    $m = [regex]::Match($v, '^rgba?\(\s*([\d.]+%?)\s*,\s*([\d.]+%?)\s*,\s*([\d.]+%?)')
    if ($m.Success) {
        $parts = 1..3 | ForEach-Object {
            $c = $m.Groups[$_].Value
            $n = if ($c.EndsWith('%')) { [double]::Parse($c.TrimEnd('%'), $inv) * 2.55 } else { [double]::Parse($c, $inv) }
            [int][Math]::Round([Math]::Max(0, [Math]::Min(255, $n)))
        }
        return '#{0:x2}{1:x2}{2:x2}' -f $parts[0], $parts[1], $parts[2]
    }
    $named = @{ black = '#000000'; white = '#ffffff'; red = '#ff0000'; green = '#008000'; blue = '#0000ff'; gray = '#808080'; grey = '#808080' }
    if ($named.ContainsKey($v)) { return $named[$v] }
    if ($v.StartsWith('url(')) { Warn "Gradient/pattern fill '$value' is not supported -> exported as black."; return '#000000' }
    Warn "Unrecognised colour '$value' -> exported as black."
    return '#000000'
}

# --- VectorDrawable -> SVG ---------------------------------------------------
function Convert-XmlToSvg($inPath, $outPath) {
    $doc = New-Object System.Xml.XmlDocument
    $doc.Load((Resolve-Path $inPath))
    $root = $doc.DocumentElement
    if ($root.LocalName -ne 'vector') { Fail "$inPath is not a <vector> drawable (root is <$($root.LocalName)>)." }

    $vw = Get-Num (Get-AndroidAttr $root 'viewportWidth') (Get-Num (Get-AndroidAttr $root 'width') 24)
    $vh = Get-Num (Get-AndroidAttr $root 'viewportHeight') (Get-Num (Get-AndroidAttr $root 'height') 24)
    if ((Get-AndroidAttr $root 'tint')) { Warn "android:tint is dropped (SVG has no equivalent)." }

    $body = New-Object System.Collections.Generic.List[string]
    $script:pathCount = 0

    function Add-SvgPath($node, $indent) {
        $d = Get-AndroidAttr $node 'pathData'
        if (-not $d) { Warn "<path> without android:pathData skipped."; return }
        $d = ($d -split '\s+' | Where-Object { $_ }) -join ' '

        $attrs = New-Object System.Collections.Generic.List[string]
        $fill = Convert-AndroidColor (Get-AndroidAttr $node 'fillColor')
        if ($null -eq $fill) { $attrs.Add('fill="none"') } else { $attrs.Add("fill=`"$($fill.Color)`"") }

        $fillAlpha = Get-AndroidAttr $node 'fillAlpha'
        $alpha = if ($fillAlpha) { Get-Num $fillAlpha 1 } elseif ($fill -and $null -ne $fill.Alpha) { $fill.Alpha } else { $null }
        if ($null -ne $alpha -and $alpha -lt 1) { $attrs.Add("fill-opacity=`"$(Format-Num $alpha)`"") }
        if ((Get-AndroidAttr $node 'fillType') -eq 'evenOdd') { $attrs.Add('fill-rule="evenodd"') }

        $stroke = Convert-AndroidColor (Get-AndroidAttr $node 'strokeColor')
        if ($stroke) {
            $attrs.Add("stroke=`"$($stroke.Color)`"")
            $sw = Get-AndroidAttr $node 'strokeWidth'
            if ($sw) { $attrs.Add("stroke-width=`"$(Format-Num (Get-Num $sw 1))`"") }
            $sa = Get-AndroidAttr $node 'strokeAlpha'
            $sAlpha = if ($sa) { Get-Num $sa 1 } elseif ($null -ne $stroke.Alpha) { $stroke.Alpha } else { $null }
            if ($null -ne $sAlpha -and $sAlpha -lt 1) { $attrs.Add("stroke-opacity=`"$(Format-Num $sAlpha)`"") }
            $cap = Get-AndroidAttr $node 'strokeLineCap'
            if ($cap) { $attrs.Add("stroke-linecap=`"$($cap.ToLowerInvariant())`"") }
            $join = Get-AndroidAttr $node 'strokeLineJoin'
            if ($join) { $attrs.Add("stroke-linejoin=`"$($join.ToLowerInvariant())`"") }
            $miter = Get-AndroidAttr $node 'strokeMiterLimit'
            if ($miter) { $attrs.Add("stroke-miterlimit=`"$(Format-Num (Get-Num $miter 4))`"") }
        }

        $name = Get-AndroidAttr $node 'name'
        if ($name) { $attrs.Add("id=`"$name`"") }

        $body.Add("$indent<path $($attrs -join ' ')")
        $body.Add("$indent      d=`"$d`" />")
        $script:pathCount++
    }

    function Get-GroupTransform($node) {
        $tx = Get-Num (Get-AndroidAttr $node 'translateX') 0
        $ty = Get-Num (Get-AndroidAttr $node 'translateY') 0
        $sx = Get-Num (Get-AndroidAttr $node 'scaleX') 1
        $sy = Get-Num (Get-AndroidAttr $node 'scaleY') 1
        $rot = Get-Num (Get-AndroidAttr $node 'rotation') 0
        $px = Get-Num (Get-AndroidAttr $node 'pivotX') 0
        $py = Get-Num (Get-AndroidAttr $node 'pivotY') 0
        $ops = New-Object System.Collections.Generic.List[string]
        if ($tx -ne 0 -or $ty -ne 0 -or $px -ne 0 -or $py -ne 0) {
            $ops.Add("translate($(Format-Num ($px + $tx)),$(Format-Num ($py + $ty)))")
        }
        if ($rot -ne 0) { $ops.Add("rotate($(Format-Num $rot))") }
        if ($sx -ne 1 -or $sy -ne 1) { $ops.Add("scale($(Format-Num $sx),$(Format-Num $sy))") }
        if ($px -ne 0 -or $py -ne 0) { $ops.Add("translate($(Format-Num (-$px)),$(Format-Num (-$py)))") }
        return ($ops -join ' ')
    }

    function Walk($parent, $indent) {
        foreach ($node in $parent.ChildNodes) {
            if ($node.NodeType -ne [System.Xml.XmlNodeType]::Element) { continue }
            switch ($node.LocalName) {
                'path' { Add-SvgPath $node $indent }
                'group' {
                    if ($node.SelectNodes('*') | Where-Object { $_.LocalName -eq 'clip-path' }) {
                        Warn "<clip-path> inside <group> is not supported -> ignored."
                    }
                    $t = Get-GroupTransform $node
                    if ($t) {
                        $body.Add("$indent<g transform=`"$t`">")
                        Walk $node ($indent + '  ')
                        $body.Add("$indent</g>")
                    } else {
                        Walk $node $indent
                    }
                }
                'clip-path' { Warn "<clip-path> is not supported -> ignored." }
                default { Warn "<$($node.LocalName)> is not supported -> ignored." }
            }
        }
    }

    Walk $root '  '
    if ($script:pathCount -eq 0) { Fail "No <path> found in $inPath." }

    $out = New-Object System.Collections.Generic.List[string]
    $out.Add('<?xml version="1.0" encoding="UTF-8"?>')
    $out.Add("<!-- Generated by scripts/vector-convert.ps1 from $(Split-Path -Leaf $inPath) -->")
    $out.Add("<svg xmlns=`"$SVG_NS`" width=`"$(Format-Num $vw)`" height=`"$(Format-Num $vh)`" viewBox=`"0 0 $(Format-Num $vw) $(Format-Num $vh)`">")
    $out.AddRange($body)
    $out.Add('</svg>')
    $out.Add('')

    [IO.File]::WriteAllText($outPath, ($out -join "`r`n"), (New-Object Text.UTF8Encoding $false))
    Ok "$script:pathCount path(s) -> $outPath"
}

# --- SVG -> VectorDrawable --------------------------------------------------
function Convert-SvgToXml($inPath, $outPath, $sizeDp) {
    $doc = New-Object System.Xml.XmlDocument
    $doc.XmlResolver = $null
    $doc.Load((Resolve-Path $inPath))
    $root = $doc.DocumentElement
    if ($root.LocalName -ne 'svg') { Fail "$inPath is not an <svg> file (root is <$($root.LocalName)>)." }

    $vw = $null; $vh = $null
    $viewBox = $root.GetAttribute('viewBox')
    if ($viewBox) {
        $nums = $viewBox -split '[\s,]+' | Where-Object { $_ }
        if ($nums.Count -eq 4) {
            if ((Get-Num $nums[0] 0) -ne 0 -or (Get-Num $nums[1] 0) -ne 0) {
                Warn "viewBox with a non-zero origin ($viewBox) -> the offset is ignored, paths may be shifted."
            }
            $vw = Get-Num $nums[2] $null
            $vh = Get-Num $nums[3] $null
        }
    }
    if ($null -eq $vw) { $vw = Get-Num $root.GetAttribute('width') 24 }
    if ($null -eq $vh) { $vh = Get-Num $root.GetAttribute('height') 24 }

    # Inline "style" wins over presentation attributes, like in a browser.
    function Get-Prop($node, $name) {
        $style = $node.GetAttribute('style')
        if ($style) {
            $m = [regex]::Match($style, "(?:^|;)\s*$([regex]::Escape($name))\s*:\s*([^;]+)")
            if ($m.Success) { return $m.Groups[1].Value.Trim() }
        }
        $v = $node.GetAttribute($name)
        if ([string]::IsNullOrWhiteSpace($v)) { return $null }
        return $v.Trim()
    }

    $body = New-Object System.Collections.Generic.List[string]
    $script:pathCount = 0

    function Add-VectorPath($node) {
        $d = Get-Prop $node 'd'
        if (-not $d) { Warn "<path> without 'd' skipped."; return }
        $d = ($d -split '\s+' | Where-Object { $_ }) -join ' '

        $lines = New-Object System.Collections.Generic.List[string]
        $fillRaw = Get-Prop $node 'fill'
        $fill = if ($null -eq $fillRaw) { '#000000' } else { Convert-SvgColor $fillRaw }  # SVG default fill is black
        if ($fill -ne 'none') { $lines.Add("        android:fillColor=`"$fill`"") }

        $fillOpacity = Get-Prop $node 'fill-opacity'
        $opacity = Get-Prop $node 'opacity'
        $alpha = 1.0
        if ($fillOpacity) { $alpha *= (Get-Num $fillOpacity 1) }
        if ($opacity) { $alpha *= (Get-Num $opacity 1) }
        if ($alpha -lt 1) { $lines.Add("        android:fillAlpha=`"$(Format-Num $alpha)`"") }

        $rule = Get-Prop $node 'fill-rule'
        if ($rule -and $rule.ToLowerInvariant() -eq 'evenodd') { $lines.Add('        android:fillType="evenOdd"') }

        $strokeRaw = Get-Prop $node 'stroke'
        if ($strokeRaw) {
            $stroke = Convert-SvgColor $strokeRaw
            if ($stroke -ne 'none') {
                $lines.Add("        android:strokeColor=`"$stroke`"")
                $sw = Get-Prop $node 'stroke-width'
                $lines.Add("        android:strokeWidth=`"$(Format-Num (Get-Num $sw 1))`"")
                $so = Get-Prop $node 'stroke-opacity'
                if ($so -and (Get-Num $so 1) -lt 1) { $lines.Add("        android:strokeAlpha=`"$(Format-Num (Get-Num $so 1))`"") }
                $cap = Get-Prop $node 'stroke-linecap'
                if ($cap) { $lines.Add("        android:strokeLineCap=`"$($cap.ToLowerInvariant())`"") }
                $join = Get-Prop $node 'stroke-linejoin'
                if ($join) { $lines.Add("        android:strokeLineJoin=`"$($join.ToLowerInvariant())`"") }
                $miter = Get-Prop $node 'stroke-miterlimit'
                if ($miter) { $lines.Add("        android:strokeMiterLimit=`"$(Format-Num (Get-Num $miter 4))`"") }
            }
        }

        $body.Add('    <path')
        $body.AddRange($lines)
        $body.Add("        android:pathData=`"$d`" />")
        $script:pathCount++
    }

    function Walk($parent) {
        foreach ($node in $parent.ChildNodes) {
            if ($node.NodeType -ne [System.Xml.XmlNodeType]::Element) { continue }
            switch ($node.LocalName) {
                'path' { Add-VectorPath $node }
                'g' {
                    $t = $node.GetAttribute('transform')
                    if ($t) { Fail "<g transform=`"$t`"> is not supported. Flatten transforms in your editor (Inkscape: Edit > Preferences > Behavior > Transforms > Store as optimized, then ungroup)." }
                    Walk $node
                }
                { $_ -in 'defs', 'metadata', 'title', 'desc', 'namedview', 'style' } { }
                { $_ -in 'rect', 'circle', 'ellipse', 'line', 'polyline', 'polygon', 'text' } {
                    Warn "<$($node.LocalName)> skipped: convert it to a path first (Illustrator/Inkscape: Object > Path > Object to Path)."
                }
                default { Warn "<$($node.LocalName)> is not supported -> ignored." }
            }
        }
    }

    Walk $root
    if ($script:pathCount -eq 0) { Fail "No <path> found in $inPath." }

    $out = New-Object System.Collections.Generic.List[string]
    $out.Add('<?xml version="1.0" encoding="utf-8"?>')
    $out.Add("<vector xmlns:android=`"$ANDROID_NS`"")
    $out.Add("    android:width=`"$(Format-Num $sizeDp)dp`"")
    $out.Add("    android:height=`"$(Format-Num $sizeDp)dp`"")
    $out.Add("    android:viewportWidth=`"$(Format-Num $vw)`"")
    $out.Add("    android:viewportHeight=`"$(Format-Num $vh)`">")
    $out.AddRange($body)
    $out.Add('</vector>')
    $out.Add('')

    [IO.File]::WriteAllText($outPath, ($out -join "`r`n"), (New-Object Text.UTF8Encoding $false))
    Ok "$script:pathCount path(s) -> $outPath"
}

# --- Preview -----------------------------------------------------------------

function Find-Browser {
    foreach ($name in 'msedge', 'chrome') {
        $cmd = Get-Command $name -ErrorAction SilentlyContinue
        if ($cmd) { return $cmd.Source }
    }
    $candidates = @(
        "${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe"
        "$env:ProgramFiles\Microsoft\Edge\Application\msedge.exe"
        "$env:ProgramFiles\Google\Chrome\Application\chrome.exe"
        "${env:ProgramFiles(x86)}\Google\Chrome\Application\chrome.exe"
    )
    foreach ($c in $candidates) { if (Test-Path $c) { return $c } }
    return $null
}

<#
    Rasterises $Generated to a PNG. VectorDrawables can't be rendered directly,
    so they are converted back to a temporary SVG first — which also proves the
    generated XML round-trips cleanly.
#>
function New-Preview {
    param(
        [Parameter(Mandatory)][string]$Generated,
        [Parameter(Mandatory)][string]$SourcePath,
        [string]$Destination,
        [int]$Size
    )

    $browser = Find-Browser
    if (-not $browser) {
        Warn "No Edge/Chrome found; skipping the preview."
        return
    }

    if (-not $Destination) {
        # A PNG dropped in res/ would be compiled in as a drawable: keep it out.
        $genDir = Split-Path -Parent $Generated
        $baseDir = if ($genDir -match '[\\/]res[\\/]') { Split-Path -Parent $SourcePath } else { $genDir }
        $stem = [IO.Path]::GetFileNameWithoutExtension($Generated)
        $Destination = Join-Path $baseDir "${stem}_preview.png"
    }
    if (-not [IO.Path]::IsPathRooted($Destination)) {
        $Destination = Join-Path (Get-Location).ProviderPath $Destination
    }
    $Destination = [IO.Path]::GetFullPath($Destination)

    $temp = $null
    try {
        $svgToRender = $Generated
        if ([IO.Path]::GetExtension($Generated).ToLowerInvariant() -eq '.xml') {
            $temp = [IO.Path]::Combine([IO.Path]::GetTempPath(), "vecprev_$([guid]::NewGuid().ToString('N')).svg")
            Convert-XmlToSvg $Generated $temp | Out-Null
            $svgToRender = $temp
        }

        $uri = 'file:///' + ($svgToRender -replace '\\', '/')
        # Edge chats on stderr even when it succeeds, and PowerShell 5.1 turns
        # that into a terminating NativeCommandError — so run it detached and
        # park both streams in temp files.
        $log = [IO.Path]::Combine([IO.Path]::GetTempPath(), "vecprev_$([guid]::NewGuid().ToString('N')).log")
        $browserArgs = @(
            '--headless', '--disable-gpu', '--log-level=3'
            "--screenshot=$Destination"
            "--window-size=$Size,$Size"
            '--default-background-color=FFFFFFFF'
            $uri
        )
        Start-Process -FilePath $browser -ArgumentList $browserArgs -Wait -NoNewWindow `
            -RedirectStandardOutput $log -RedirectStandardError "$log.err" | Out-Null
        Remove-Item $log, "$log.err" -Force -ErrorAction SilentlyContinue

        if (Test-Path $Destination) {
            Ok "preview -> $Destination"
        } else {
            Warn "The browser did not produce $Destination."
        }
    } finally {
        if ($temp -and (Test-Path $temp)) { Remove-Item $temp -Force -ErrorAction SilentlyContinue }
    }
}

# --- Main --------------------------------------------------------------------
if (-not (Test-Path $Path)) { Fail "Input file not found: $Path" }
$inPath = (Resolve-Path $Path).Path
$ext = [IO.Path]::GetExtension($inPath).ToLowerInvariant()
if ($ext -notin '.xml', '.svg') { Fail "Expected a .xml or .svg input, got '$ext'." }

if (-not $OutFile) {
    $target = if ($ext -eq '.xml') { '.svg' } else { '.xml' }
    $OutFile = [IO.Path]::ChangeExtension($inPath, $target)
}
if (-not [IO.Path]::IsPathRooted($OutFile)) { $OutFile = Join-Path (Get-Location).ProviderPath $OutFile }
$OutFile = [IO.Path]::GetFullPath($OutFile)
if ((Test-Path $OutFile) -and -not $Force) { Fail "$OutFile already exists. Re-run with -Force to overwrite." }
$outDir = Split-Path -Parent $OutFile
if ($outDir -and -not (Test-Path $outDir)) { New-Item -ItemType Directory -Path $outDir -Force | Out-Null }
if ($inPath -eq $OutFile) { Fail "Input and output are the same file." }

if ($ext -eq '.xml') {
    Info "VectorDrawable -> SVG"
    Convert-XmlToSvg $inPath $OutFile
} else {
    Info "SVG -> VectorDrawable"
    Convert-SvgToXml $inPath $OutFile $SizeDp
}

if ($Preview) {
    New-Preview -Generated $OutFile -SourcePath $inPath -Destination $PreviewOut -Size $PreviewSize
}
