param([Parameter(Mandatory = $true)][string]$WorkDir, [ValidateSet('fa', 'en')][string]$Language = 'fa')

$ErrorActionPreference = 'Stop'
$work = (Resolve-Path -LiteralPath $WorkDir).ProviderPath
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..\..')).ProviderPath.TrimEnd('\') + '\'
if (($work.TrimEnd('\') + '\').StartsWith($root, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Use the external private workspace.'
}
$reviewFile = Join-Path $work 'sms-review.jsonl'
$labelsFile = Join-Path $work 'sms-labels.jsonl'
$cursorFile = Join-Path $work 'sms-review-state.json'
$utf8 = [Text.UTF8Encoding]::new($false)
$messages = Get-Content -Raw -Encoding UTF8 (Join-Path $PSScriptRoot 'review-strings.json') | ConvertFrom-Json
$ui = $messages.$Language
$categories = @('PROMOTION', 'AUTHENTICATION', 'FINANCIAL', 'ACCOUNT_SECURITY', 'SERVICE',
    'MIXED_SERVICE_PROMOTION', 'PERSONAL', 'UNKNOWN')
$suffixes = @('promotion', 'authentication', 'financial', 'security', 'service', 'mixed', 'personal', 'unknown')
$resourceFolder = if ($Language -eq 'fa') { 'values-fa' } else { 'values' }
[xml]$androidStrings = Get-Content -Raw -Encoding UTF8 (Join-Path $root "app\src\main\res\$resourceFolder\classification.xml")
$resources = @{}
foreach ($entry in $androidStrings.resources.string) { $resources[$entry.GetAttribute('name')] = $entry.InnerText }
$names = @{}
for ($index = 0; $index -lt $categories.Count; $index++) {
    $names[$categories[$index]] = $resources["protection_category_$($suffixes[$index])"]
}
$names['POSSIBLE_AUTHENTICATION'] = $resources['protection_possible_authentication']

$groupsById = @{}
foreach ($line in [IO.File]::ReadLines($reviewFile, $utf8)) {
    try { $row = $line | ConvertFrom-Json }
    catch { throw 'The private review file could not be read. Run preparation again.' }
    $id = $row.template_group
    if (-not $id) { throw 'Prepare this workspace with Phase 4.2 before opening review.' }
    if (-not $groupsById.ContainsKey($id)) {
        $groupsById[$id] = [pscustomobject]@{ Id = $id; Direction = $row.direction; Priority = 3
            Rows = [Collections.Generic.List[object]]::new() }
    }
    $group = $groupsById[$id]
    $group.Rows.Add($row)
    $suggestion = $row.heuristic_prediction
    $priority = if ($suggestion.category -in @('PROMOTION', 'MIXED_SERVICE_PROMOTION') -or $suggestion.promotion_cue) { 0 }
        elseif ($suggestion.category -in @('UNKNOWN', 'POSSIBLE_AUTHENTICATION') -or -not $suggestion) { 1 }
        elseif ($suggestion.protection) { 2 } else { 3 }
    $group.Priority = [Math]::Min($group.Priority, $priority)
}
$reviewLock = [IO.File]::Open((Join-Path $work 'sms-review.lock'), 'OpenOrCreate', 'ReadWrite', 'None')
$labels = @{}
if ([IO.File]::Exists($labelsFile)) {
    foreach ($line in [IO.File]::ReadLines($labelsFile, $utf8)) {
        if ($line.Trim()) {
            try { $label = $line | ConvertFrom-Json }
            catch { throw 'The private labels file could not be read.' }
            $labels[$label.id] = $label
        }
    }
}
$resume = if ([IO.File]::Exists($cursorFile)) {
    Get-Content -LiteralPath $cursorFile -Raw -Encoding UTF8 | ConvertFrom-Json
}

function Save-PrivateFile($Path, [string[]]$Lines) {
    $temporary = Join-Path $work ([guid]::NewGuid().ToString('N') + '.tmp')
    try {
        [IO.File]::WriteAllLines($temporary, $Lines, $utf8)
        if ([IO.File]::Exists($Path)) { [IO.File]::Replace($temporary, $Path, $null) }
        else { [IO.File]::Move($temporary, $Path) }
    } finally {
        if ([IO.File]::Exists($temporary)) { [IO.File]::Delete($temporary) }
    }
}

Add-Type -AssemblyName PresentationFramework
[xml]$layout = @'
<Window xmlns="http://schemas.microsoft.com/winfx/2006/xaml/presentation"
        xmlns:x="http://schemas.microsoft.com/winfx/2006/xaml"
        Width="920" Height="700" MinWidth="600" MinHeight="480" WindowStartupLocation="CenterScreen"
        FontFamily="Segoe UI" FontSize="15" Background="#F4F6FA">
  <Window.Resources>
    <Style TargetType="Button">
      <Setter Property="Padding" Value="12,7"/>
      <Setter Property="Margin" Value="0,0,8,7"/>
    </Style>
  </Window.Resources>
  <DockPanel Margin="22">
    <StackPanel DockPanel.Dock="Top">
      <TextBlock x:Name="Heading" FontSize="26" FontWeight="SemiBold"/>
      <ComboBox x:Name="Direction" Width="180" HorizontalAlignment="Left" Margin="0,10,0,7"/>
      <TextBlock x:Name="Progress" Margin="0,0,0,8"/>
      <WrapPanel>
        <Button x:Name="Previous"/><Button x:Name="Next"/><Button x:Name="Pending"/>
      </WrapPanel>
    </StackPanel>
    <StackPanel DockPanel.Dock="Bottom" Margin="0,12,0,0">
      <ComboBox x:Name="Category" MinHeight="32" Margin="0,0,0,8"/>
      <WrapPanel>
        <Button x:Name="Apply" Background="#24487B" Foreground="White"/>
        <Button x:Name="Exclude"/><Button x:Name="Pause"/>
      </WrapPanel>
      <TextBlock x:Name="Status" TextWrapping="Wrap" AutomationProperties.LiveSetting="Polite"/>
      <TextBlock x:Name="Shortcuts" Margin="0,4,0,0" Foreground="#475467" TextWrapping="Wrap"/>
    </StackPanel>
    <ListBox x:Name="Variants" SelectionMode="Extended" ScrollViewer.HorizontalScrollBarVisibility="Disabled"
             HorizontalContentAlignment="Stretch" VirtualizingPanel.IsVirtualizing="True"/>
  </DockPanel>
</Window>
'@
$window = [Windows.Markup.XamlReader]::Load([Xml.XmlNodeReader]::new($layout))
$window.Title = $ui.title
if ($Language -eq 'fa') { $window.FlowDirection = 'RightToLeft' }
$window.FindName('Heading').Text = $ui.title
$window.FindName('Shortcuts').Text = $ui.shortcuts
foreach ($name in @('Previous', 'Next', 'Pending', 'Apply', 'Exclude', 'Pause')) {
    $window.FindName($name).Content = $ui.($name.ToLowerInvariant())
}
$direction = $window.FindName('Direction')
$direction.ItemsSource = $ui.directions
$category = $window.FindName('Category')
$category.ItemsSource = @(for ($index = 0; $index -lt $categories.Count; $index++) {
    '{0}. {1}' -f ($index + 1), $names[$categories[$index]]
})
$variants = $window.FindName('Variants')
$status = $window.FindName('Status')
$progress = $window.FindName('Progress')
$directions = @('incoming', 'outgoing', 'other')
$script:queue = @()
$script:position = 0

function Is-Reviewed($Row) {
    return ($labels.ContainsKey($Row.id) -or $null -ne $Row.verified_label)
}

function Show-Group {
    $variants.Items.Clear()
    $category.SelectedIndex = -1
    if (-not $script:queue.Count) {
        $progress.Text = $ui.none
        return
    }
    $current = $script:queue[$script:position]
    $decided = @($current.Rows | Where-Object { Is-Reviewed $_ }).Count
    $progress.Text = $ui.progress -f ($script:position + 1), $script:queue.Count, $current.Rows.Count, $decided
    $buckets = [ordered]@{}
    foreach ($row in $current.Rows) {
        $manual = $labels[$row.id]
        $suggested = $row.heuristic_prediction.category
        $decision = if ($manual.exclude) { $ui.excluded }
            elseif ($manual.category) { $names[$manual.category] }
            elseif ($row.verified_label.category) { $names[$row.verified_label.category] }
            elseif ($null -ne $row.verified_label) { $ui.confirmed } else { $ui.unreviewed }
        $key = ConvertTo-Json -Compress -InputObject @($row.text, $suggested, $row.heuristic_prediction.protection, $decision)
        if (-not $buckets.Contains($key)) {
            $buckets[$key] = [pscustomobject]@{ Text = $row.text; Suggested = $suggested; Decision = $decision
                Ids = [Collections.Generic.List[string]]::new() }
        }
        $buckets[$key].Ids.Add($row.id)
    }
    foreach ($variant in $buckets.Values) {
        $item = [Windows.Controls.ListBoxItem]::new()
        $card = [Windows.Controls.StackPanel]::new()
        $meta = [Windows.Controls.TextBlock]::new()
        $suggestedName = if ($variant.Suggested) { $names[$variant.Suggested] } else { $ui.missing }
        $meta.Text = $ui.variant -f $variant.Ids.Count, $ui.suggested, $suggestedName, $variant.Decision
        $meta.FontWeight = 'SemiBold'
        $meta.TextWrapping = 'Wrap'
        $body = [Windows.Controls.TextBlock]::new()
        $body.Text = $variant.Text.Replace(' zzlinezz ', [Environment]::NewLine)
        $body.TextWrapping = 'Wrap'
        if ($body.Text -match '^[^\p{L}]*[\u0600-\u06FF]') { $body.FlowDirection = 'RightToLeft' }
        elseif ($body.Text -match '^[^\p{L}]*\p{L}') { $body.FlowDirection = 'LeftToRight' }
        [void]$card.Children.Add($meta)
        [void]$card.Children.Add($body)
        $item.Padding = [Windows.Thickness]::new(10)
        $item.Content = $card
        $item.Tag = $variant.Ids
        [void]$variants.Items.Add($item)
    }
}

function Next-Pending {
    for ($offset = 1; $offset -le $script:queue.Count; $offset++) {
        $index = ($script:position + $offset) % $script:queue.Count
        foreach ($row in $script:queue[$index].Rows) {
            if (-not (Is-Reviewed $row)) {
                $script:position = $index
                Show-Group
                return
            }
        }
    }
    $status.Text = $ui.none
}

function Save-Decision([bool]$Exclude) {
    if (-not $variants.SelectedItems.Count -or (-not $Exclude -and $category.SelectedIndex -lt 0)) {
        $status.Text = $ui.select
        return
    }
    $ids = @($variants.SelectedItems | ForEach-Object { $_.Tag | ForEach-Object { $_ } })
    if ($ids.Count -gt 1 -and [Windows.MessageBox]::Show($window, ($ui.bulk -f $ids.Count), $ui.title,
            'YesNo', 'Question', 'No') -ne 'Yes') { return }
    $updated = $labels.Clone()
    foreach ($id in $ids) {
        $updated[$id] = if ($Exclude) { @{ id = $id; exclude = $true } }
            else { @{ id = $id; category = $categories[$category.SelectedIndex] } }
    }
    try {
        $lines = @(foreach ($id in ($updated.Keys | Sort-Object)) {
            ConvertTo-Json -Compress -InputObject $updated[$id]
        })
        Save-PrivateFile $labelsFile $lines
    } catch {
        $status.Text = $ui.save_error
        return
    }
    $labels.Clear()
    foreach ($id in $updated.Keys) { $labels[$id] = $updated[$id] }
    Show-Group
    $status.Text = $ui.saved
}

$direction.Add_SelectionChanged({
    if ($direction.SelectedIndex -lt 0) { return }
    $selected = $directions[$direction.SelectedIndex]
    $script:queue = @($groupsById.Values | Where-Object Direction -eq $selected | Sort-Object Priority, Id)
    $script:position = 0
    if ($resume.direction -eq $selected) {
        for ($index = 0; $index -lt $script:queue.Count; $index++) {
            if ($script:queue[$index].Id -eq $resume.group) { $script:position = $index; break }
        }
    }
    $status.Text = ''
    Show-Group
})
$window.FindName('Previous').Add_Click({
    if ($script:position -gt 0) { $script:position--; Show-Group }
})
$window.FindName('Next').Add_Click({
    if ($script:position + 1 -lt $script:queue.Count) { $script:position++; Show-Group }
})
$window.FindName('Pending').Add_Click({ Next-Pending })
$window.FindName('Apply').Add_Click({ Save-Decision $false })
$window.FindName('Exclude').Add_Click({ Save-Decision $true })
$window.FindName('Pause').Add_Click({ $window.Close() })
$window.Add_PreviewKeyDown({
    param($sender, $event)
    if ($event.KeyboardDevice.Modifiers -eq 'Control' -and $event.Key -eq 'Return') {
        $event.Handled = $true
        Save-Decision $false
    } elseif ($event.KeyboardDevice.Modifiers -eq 'Control' -and $event.Key -eq 'G') {
        $event.Handled = $true
        Next-Pending
    } elseif ($event.KeyboardDevice.Modifiers -eq 'None' -and $event.Key.ToString() -match '^(?:D|NumPad)([1-8])$') {
        $category.SelectedIndex = [int]$Matches[1] - 1
        $event.Handled = $true
    }
})
$window.Add_Closing({
    param($sender, $event)
    if ($direction.SelectedIndex -ge 0 -and $script:queue.Count) {
        try {
            Save-PrivateFile $cursorFile @((ConvertTo-Json -Compress -InputObject @{
                direction = $directions[$direction.SelectedIndex]; group = $script:queue[$script:position].Id
            }))
        } catch {
            $status.Text = $ui.save_error
            $event.Cancel = $true
        }
    }
})
$initialDirection = [Array]::IndexOf($directions, $resume.direction)
$direction.SelectedIndex = [Math]::Max(0, $initialDirection)
try { [void]$window.ShowDialog() }
finally { $reviewLock.Dispose() }
