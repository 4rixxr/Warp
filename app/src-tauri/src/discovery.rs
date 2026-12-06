//! Pencarian perangkat lewat mDNS (`_warp._tcp`). Berbasis peristiwa, tanpa polling.
//! Hanya mengumumkan nama dan alamat; kode pairing tidak pernah dikirim lewat mDNS.
use mdns_sd::{ServiceDaemon, ServiceEvent, ServiceInfo};
use serde::Serialize;
use std::collections::BTreeMap;
use std::sync::{Arc, Mutex};
use tauri::{AppHandle, Emitter};

const SERVICE: &str = "_warp._tcp.local.";

#[derive(Serialize, Clone)]
pub struct Device { pub id: String, pub name: String, pub os: String, pub address: String }

#[derive(Default)]
struct State { found: BTreeMap<String, Device>, own: Option<String> }

#[derive(Default)]
pub struct Discovery { daemon: Mutex<Option<ServiceDaemon>>, state: Arc<Mutex<State>> }

fn publish(app: &AppHandle, state: &State) {
    let list: Vec<Device> = state.found.values().filter(|d| Some(&d.id) != state.own.as_ref()).cloned().collect();
    let _ = app.emit("devices", list);
}

impl Discovery {
    pub fn start(&self, app: AppHandle) -> Result<(), String> {
        let daemon = ServiceDaemon::new().map_err(|e| e.to_string())?;
        let events = daemon.browse(SERVICE).map_err(|e| e.to_string())?;
        let state = self.state.clone();
        std::thread::spawn(move || {
            while let Ok(event) = events.recv() {
                let Ok(mut s) = state.lock() else { break };
                match event {
                    ServiceEvent::ServiceResolved(info) => {
                        let id = info.get_fullname().to_string();
                        let address: Vec<String> = info.get_addresses().iter().map(|a| a.to_string())
                            .filter(|a| warp_core::pair::is_local(a)).map(|a| format!("{a}:{}", info.get_port())).collect();
                        if address.is_empty() { continue; }
                        let name = id.strip_suffix(SERVICE).unwrap_or(&id).trim_end_matches('.').chars().take(48).collect();
                        let os = info.get_property_val_str("os").unwrap_or("").chars().take(16).collect();
                        s.found.insert(id.clone(), Device { id, name, os, address: address.join(",") });
                    }
                    ServiceEvent::ServiceRemoved(_, id) => { s.found.remove(&id); }
                    _ => continue,
                }
                publish(&app, &s);
            }
        });
        *self.daemon.lock().map_err(|e| e.to_string())? = Some(daemon);
        Ok(())
    }

    pub fn list(&self) -> Vec<Device> {
        self.state.lock().map(|s| s.found.values().filter(|d| Some(&d.id) != s.own.as_ref()).cloned().collect()).unwrap_or_default()
    }

    pub fn advertise(&self, name: &str, tag: &str, port: u16) -> Result<(), String> {
        let guard = self.daemon.lock().map_err(|e| e.to_string())?;
        let daemon = guard.as_ref().ok_or("pencarian perangkat tidak aktif")?;
        let clean: String = name.chars().filter(|c| c.is_ascii_alphanumeric() || *c == '-' || *c == ' ').take(40).collect();
        let instance = format!("{clean} {tag}");
        let host = format!("warp-{tag}.local.");
        let properties = [("os", "windows"), ("v", "1")];
        let info = ServiceInfo::new(SERVICE, &instance, &host, "", port, &properties[..]).map_err(|e| e.to_string())?.enable_addr_auto();
        let id = info.get_fullname().to_string();
        daemon.register(info).map_err(|e| e.to_string())?;
        if let Ok(mut s) = self.state.lock() { s.own = Some(id); }
        Ok(())
    }

    pub fn withdraw(&self) {
        let own = self.state.lock().ok().and_then(|s| s.own.clone());
        if let (Some(id), Ok(guard)) = (own, self.daemon.lock()) {
            if let Some(d) = guard.as_ref() { let _ = d.unregister(&id); }
        }
    }
}
