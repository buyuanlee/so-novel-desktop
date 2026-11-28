use std::fs;
use std::net::TcpListener;
use std::path::{Path, PathBuf};
use std::process::{Child, Command, Stdio};
use std::sync::Mutex;
use tauri::{Manager, RunEvent, State};

struct BackendState {
    base_url: String,
    child: Mutex<Option<Child>>,
}

#[tauri::command]
fn get_backend_url(state: State<'_, BackendState>) -> String {
    state.base_url.clone()
}

fn find_free_port() -> u16 {
    let listener = TcpListener::bind("127.0.0.1:0").expect("failed to bind localhost port");
    listener.local_addr().unwrap().port()
}

fn copy_dir_recursive(src: &Path, dst: &Path) -> std::io::Result<()> {
    fs::create_dir_all(dst)?;
    for entry in fs::read_dir(src)? {
        let entry = entry?;
        let file_type = entry.file_type()?;
        let target = dst.join(entry.file_name());
        if file_type.is_dir() {
            copy_dir_recursive(&entry.path(), &target)?;
        } else if !target.exists() {
            fs::copy(entry.path(), &target)?;
        }
    }
    Ok(())
}

fn ensure_writable_data_dir(
    app_data_dir: &Path,
    resource_dir: &Path,
    downloads_dir: Option<PathBuf>,
) -> std::io::Result<PathBuf> {
    fs::create_dir_all(app_data_dir)?;

    let config_dst = app_data_dir.join("config.ini");
    let rules_dst = app_data_dir.join("rules");

    let dev_bundle_dir = PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("../../bundle");
    let res_root = if resource_dir.join("resources/config.ini").exists() {
        resource_dir.join("resources")
    } else if resource_dir.join("config.ini").exists() {
        resource_dir.to_path_buf()
    } else {
        dev_bundle_dir
    };

    if !config_dst.exists() {
        let src_cfg = res_root.join("config.ini");
        let mut content = fs::read_to_string(&src_cfg)?;
        if let Some(dl) = downloads_dir {
            let sonovel_dl = dl.join("SoNovel");
            let _ = fs::create_dir_all(&sonovel_dl);
            content = content.replace(
                "download-path = downloads",
                &format!("download-path = {}", sonovel_dl.display()),
            );
        }
        fs::write(&config_dst, content)?;
    }

    if !rules_dst.exists() {
        let src_rules = res_root.join("rules");
        if src_rules.exists() {
            copy_dir_recursive(&src_rules, &rules_dst)?;
        }
    }

    Ok(config_dst)
}

fn resolve_java_and_jar(resource_dir: &Path) -> (PathBuf, PathBuf) {
    let manifest_dir = PathBuf::from(env!("CARGO_MANIFEST_DIR"));
    let repo_root = manifest_dir.join("../..");

    let res_dir = if resource_dir.join("resources/app.jar").exists() {
        resource_dir.join("resources")
    } else {
        resource_dir.to_path_buf()
    };

    let jar_candidates = [
        res_dir.join("app.jar"),
        repo_root.join("target/app-jar-with-dependencies.jar"),
        repo_root.join("target/app.jar"),
    ];
    let jar_path = jar_candidates
        .into_iter()
        .find(|p| p.exists())
        .expect("找不到 app.jar，请先构建 Java 后端 (mvn package)");

    let java_candidates = [
        res_dir.join("runtime/Contents/Home/bin/java"),
        res_dir.join("runtime/bin/java"),
        PathBuf::from("/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home/bin/java"),
        PathBuf::from("/usr/bin/java"),
    ];

    let java_bin = if let Ok(java_home) = std::env::var("JAVA_HOME") {
        let p = PathBuf::from(java_home).join("bin/java");
        if p.exists() {
            p
        } else {
            java_candidates
                .into_iter()
                .find(|c| c.exists())
                .unwrap_or_else(|| PathBuf::from("java"))
        }
    } else {
        java_candidates
            .into_iter()
            .find(|c| c.exists())
            .unwrap_or_else(|| PathBuf::from("java"))
    };

    (java_bin, jar_path)
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    let port = find_free_port();
    let base_url = format!("http://127.0.0.1:{}", port);

    let app = tauri::Builder::default()
        .plugin(tauri_plugin_dialog::init())
        .plugin(tauri_plugin_opener::init())
        .setup(move |app| {
            let app_data_dir = app
                .path()
                .app_data_dir()
                .expect("unable to resolve app_data_dir");
            let resource_dir = app
                .path()
                .resource_dir()
                .expect("unable to resolve resource_dir");
            let downloads_dir = app.path().download_dir().ok();

            let config_path =
                ensure_writable_data_dir(&app_data_dir, &resource_dir, downloads_dir)
                    .expect("failed to initialize data directory");

            let (java_bin, jar_path) = resolve_java_and_jar(&resource_dir);
            let pid = std::process::id();

            let child = Command::new(&java_bin)
                .current_dir(&app_data_dir)
                .arg("-XX:+UseZGC")
                .arg("-XX:+ZGenerational")
                .arg("-Ddesktop.mode=1")
                .arg(format!("-Ddesktop.pid={}", pid))
                .arg("-Dmode=web")
                .arg("-Dweb.host=127.0.0.1")
                .arg(format!("-Dweb.port={}", port))
                .arg(format!("-Dconfig.file={}", config_path.display()))
                .arg("-jar")
                .arg(&jar_path)
                .stdout(Stdio::null())
                .stderr(Stdio::null())
                .spawn()
                .expect("failed to spawn Java sidecar");

            app.manage(BackendState {
                base_url: base_url.clone(),
                child: Mutex::new(Some(child)),
            });

            Ok(())
        })
        .invoke_handler(tauri::generate_handler![get_backend_url])
        .build(tauri::generate_context!())
        .expect("error while building tauri application");

    app.run(|app_handle, event| {
        if let RunEvent::Exit = event {
            if let Some(state) = app_handle.try_state::<BackendState>() {
                if let Ok(mut guard) = state.child.lock() {
                    if let Some(mut child) = guard.take() {
                        #[cfg(unix)]
                        {
                            let _ = Command::new("kill")
                                .args(["-TERM", &child.id().to_string()])
                                .status();
                            for _ in 0..25 {
                                match child.try_wait() {
                                    Ok(Some(_)) => return,
                                    _ => std::thread::sleep(std::time::Duration::from_millis(100)),
                                }
                            }
                        }
                        let _ = child.kill();
                        let _ = child.wait();
                    }
                }
            }
        }
    });
}
