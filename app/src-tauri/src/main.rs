#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

#[tauri::command]
fn device_name() -> String {
    std::env::var("COMPUTERNAME").unwrap_or_else(|_| "Komputer ini".into())
}

fn main() {
    // Belum membuka port jaringan: menunggu TLS dan pairing.
    tauri::Builder::default()
        .invoke_handler(tauri::generate_handler![device_name])
        .run(tauri::generate_context!())
        .expect("gagal menjalankan Warp");
}
