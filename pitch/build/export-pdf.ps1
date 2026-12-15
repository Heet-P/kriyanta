# Exports pitch/Kriyanta-pitch.pptx to pitch/Kriyanta-pitch.pdf with PowerPoint.
$root = Resolve-Path "$PSScriptRoot\..\"
$pptx = Join-Path $root "Kriyanta-pitch.pptx"
$pdf = Join-Path $root "Kriyanta-pitch.pdf"
$app = New-Object -ComObject PowerPoint.Application
try {
  $deck = $app.Presentations.Open($pptx, $true, $false, $false)
  $deck.SaveAs($pdf, 32)
  $deck.Close()
} finally {
  $app.Quit()
  [System.Runtime.Interopservices.Marshal]::ReleaseComObject($app) | Out-Null
}
Write-Output "Wrote $pdf"
