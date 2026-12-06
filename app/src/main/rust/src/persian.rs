const SPACE: u8 = 1;
const OMIT: u8 = 2;

pub fn fold_lines(input: &[u16], line_ends: &[i32], classes: &[u8; 65536]) -> Option<Vec<u16>> {
    let mut output = Vec::with_capacity(input.len());
    let mut start = 0;
    for (index, &end) in line_ends.iter().enumerate() {
        let end = usize::try_from(end).ok()?;
        let line = input.get(start..end)?;
        if index != 0 {
            output.push(b'\n'.into());
        }
        let line_start = output.len();
        let mut pending_space = false;
        for &unit in line {
            let class = classes[usize::from(unit)];
            if class & SPACE != 0 {
                pending_space = output.len() != line_start;
            } else if class & OMIT == 0 {
                if pending_space {
                    output.push(b' '.into());
                    pending_space = false;
                }
                output.push(fold_unit(unit));
            }
        }
        start = end;
    }
    (start == input.len()).then_some(output)
}

fn fold_unit(unit: u16) -> u16 {
    match unit {
        0x064a | 0x0649 | 0x0626 => 0x06cc,
        0x0643 => 0x06a9,
        0x0622 | 0x0623 | 0x0625 | 0x0671 => 0x0627,
        0x06c0 | 0x0629 => 0x0647,
        0x0660..=0x0669 => u16::from(b'0') + (unit - 0x0660),
        0x06f0..=0x06f9 => u16::from(b'0') + (unit - 0x06f0),
        _ => unit,
    }
}
