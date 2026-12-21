fn main() {
    tauri_build::try_build(
        tauri_build::Attributes::new().app_manifest(tauri_build::AppManifest::new().commands(&[
            "restart_backend",
            "get_update_state",
            "check_update",
            "download_update",
            "install_update_now",
            "skip_update",
        ])),
    )
    .expect("failed to run tauri-build");
}
