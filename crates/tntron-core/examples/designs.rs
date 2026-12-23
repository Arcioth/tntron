//! Prints what the bundled designs register, the way the phone app gets it:
//! `cargo run -p tntron-core --example designs -- extensions > android-app/app/src/main/assets/designs.json`

fn main() -> Result<(), String> {
    let dir = std::env::args().nth(1).unwrap_or_else(|| "extensions".into());
    let designs = tntron_core::designs_in(std::path::Path::new(&dir))?;
    println!("{}", serde_json::to_string_pretty(&designs).map_err(|e| e.to_string())?);
    Ok(())
}
