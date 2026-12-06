import { useEffect, useState, type ReactNode } from "react";
import { invoke, isTauri } from "@tauri-apps/api/core";
import { listen } from "@tauri-apps/api/event";
import { getCurrentWebview } from "@tauri-apps/api/webview";
import { open } from "@tauri-apps/plugin-dialog";
import { LuHouse, LuSend, LuDownload, LuMonitorSmartphone, LuHistory, LuSettings, LuFile, LuFolderOpen, LuUpload, LuX, LuLock } from "react-icons/lu";
import icon from "./icon.svg";

type Page = "home" | "send" | "receive" | "devices" | "history" | "settings";
type Item = { path: string; name: string; size: number; count: number };
type Incoming = { from: string; files: string[]; count: number; size: number };
type Moving = { done: number; total: number; speed: number; eta: number | null };
type Done = { ok: boolean; message: string };
type Receiving = { code: string; port: number; folder: string };
const NAV = [["home", "Beranda", LuHouse], ["send", "Kirim", LuSend], ["receive", "Terima", LuDownload],
  ["devices", "Perangkat", LuMonitorSmartphone], ["history", "Riwayat", LuHistory], ["settings", "Pengaturan", LuSettings]] as const;
const size = (n: number) => { const u = ["B", "KB", "MB", "GB", "TB"]; const i = n ? Math.min(4, Math.floor(Math.log(n) / Math.log(1024))) : 0; return `${(n / 1024 ** i).toFixed(i ? 1 : 0)} ${u[i]}`; };
const readTheme = () => { try { return localStorage.getItem("warp.theme") ?? "system"; } catch { return "system"; } };

const Empty = ({ icon, title, children }: { icon: ReactNode; title: string; children: ReactNode }) =>
  <div className="empty">{icon}<h3>{title}</h3><p>{children}</p></div>;

export default function App() {
  const [page, setPage] = useState<Page>("home");
  const [items, setItems] = useState<Item[]>([]);
  const [error, setError] = useState("");
  const [theme, setTheme] = useState(readTheme);
  const [name, setName] = useState("Komputer ini");
  const [address, setAddress] = useState("");
  const [code, setCode] = useState("");
  const [receiving, setReceiving] = useState<Receiving | null>(null);
  const [ips, setIps] = useState<string[]>([]);
  const [incoming, setIncoming] = useState<Incoming | null>(null);
  const [moving, setMoving] = useState<Moving | null>(null);
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<Done | null>(null);

  useEffect(() => {
    document.documentElement.dataset.theme = theme;
    try { localStorage.setItem("warp.theme", theme); } catch { /* penyimpanan tidak tersedia */ }
  }, [theme]);

  const add = async (paths: string[]) => {
    setError("");
    try {
      const more = await invoke<Item[]>("describe", { paths });
      setItems(old => [...new Map([...old, ...more].map(i => [i.path, i])).values()]);
    } catch (e) { setError(String(e)); }
  };

  useEffect(() => {
    if (!isTauri()) return;
    invoke<string>("device_name").then(setName).catch(() => {});
    const stops = [
      listen<Incoming>("incoming", e => { setIncoming(e.payload); setResult(null); setPage("receive"); }),
      listen<Moving>("progress", e => { setIncoming(null); setBusy(true); setMoving(e.payload); }),
      listen<Done>("finished", e => { setIncoming(null); setBusy(false); setMoving(null); setResult(e.payload); }),
      getCurrentWebview().onDragDropEvent(e => { if (e.payload.type === "drop") { setPage("send"); add(e.payload.paths); } }),
    ];
    return () => { stops.forEach(s => s.then(off => off())); };
  }, []);

  const pick = async (directory: boolean) => {
    const chosen = await open({ multiple: true, directory });
    if (chosen) add(Array.isArray(chosen) ? chosen : [chosen]);
  };
  const start = async () => {
    setError("");
    try { setReceiving(await invoke<Receiving>("start_receiving")); setIps(await invoke<string[]>("addresses")); }
    catch (e) { setError(String(e)); }
  };
  const stop = async () => { await invoke("stop_receiving"); setReceiving(null); setIncoming(null); };
  const send = async () => {
    setError(""); setResult(null); setBusy(true);
    try { await invoke("send_files", { address, code, paths: items.map(i => i.path) }); }
    catch (e) { setBusy(false); setError(String(e)); }
  };
  const answer = (accept: boolean) => { setIncoming(null); if (accept) setBusy(true); invoke("respond", { accept }); };
  const total = items.reduce((s, i) => s + i.size, 0);
  const status = <>
    {busy && <section aria-live="polite">
      <progress max={moving?.total || 1} value={moving?.done ?? 0} />
      <div className="row head"><span>{moving ? `${size(moving.done)} / ${size(moving.total)} · ${size(moving.speed)}/dtk${moving.eta != null ? ` · sisa ${moving.eta} dtk` : ""}` : "Menghubungkan, menunggu persetujuan penerima..."}</span>
        <button onClick={() => invoke("cancel_transfer")}>Batalkan</button></div>
    </section>}
    {result && <p role="status" className={result.ok ? "ok" : "bad"}>{result.message}</p>}
    {error && <p role="alert" className="bad">{error}</p>}
  </>;
  const title = NAV.find(n => n[0] === page)![1];

  return <div className="app" onDragOver={e => e.preventDefault()} onDrop={e => e.preventDefault()}>
    <header>
      <div className="brand"><img src={icon} alt="" />Warp</div>
      <div className="status"><LuLock />{receiving ? "Siap menerima" : "Jaringan lokal, terenkripsi"}</div>
      <button className="ghost" aria-label="Pengaturan" onClick={() => setPage("settings")}><LuSettings /></button>
    </header>
    <nav>{NAV.map(([id, label, Icon]) => <button key={id} className={page === id ? "on" : ""} onClick={() => setPage(id)}><Icon />{label}</button>)}</nav>
    <main>
      <h1>{page === "home" ? name : title}</h1>
      {page === "home" && <>
        <p className="sub">Berbagi file langsung antarperangkat, lewat Wi-Fi atau kabel.</p>
        <div className="actions">
          <button className="primary" onClick={() => setPage("send")}><LuSend />Kirim file</button>
          <button onClick={() => setPage("receive")}><LuDownload />Terima file</button>
        </div>
        <h2>Transfer</h2>{busy || result ? status : <p className="sub">Belum ada transfer pada sesi ini.</p>}
      </>}
      {page === "send" && <>
        <div className="drop">
          <LuUpload /><h3>Tarik file atau folder ke jendela ini</h3>
          <div className="actions">
            <button onClick={() => pick(false)}><LuFile />Pilih file</button>
            <button onClick={() => pick(true)}><LuFolderOpen />Pilih folder</button>
          </div>
        </div>
        {items.length > 0 && <>
          <div className="row head"><b>{items.reduce((s, i) => s + i.count, 0)} file · {size(total)}</b><button className="ghost" onClick={() => setItems([])}>Hapus semua</button></div>
          <ul>{items.map(i => <li className="row" key={i.path}>
            <span className="thumb"><LuFile /></span><span className="path">{i.name}</span><span className="sub">{size(i.size)}</span>
            <button className="ghost" aria-label={`Hapus ${i.name}`} onClick={() => setItems(items.filter(x => x.path !== i.path))}><LuX /></button></li>)}</ul>
        </>}
        <h2>Perangkat tujuan</h2>
        <p className="sub">Di perangkat penerima buka Terima, lalu salin alamat dan kodenya ke sini.</p>
        <div className="actions">
          <input aria-label="Alamat IP penerima" placeholder="Alamat IP, mis. 192.168.1.5" value={address} onChange={e => setAddress(e.target.value)} />
          <input aria-label="Kode pairing" placeholder="XXXX-XXXX-XXXX-XXXX" value={code} onChange={e => setCode(e.target.value.toUpperCase())} />
          <button className="primary" disabled={busy || !items.length || !address.trim() || !code.trim()} onClick={send}><LuSend />Kirim</button>
        </div>
        {status}
      </>}
      {page === "receive" && <>
        {!receiving ? <>
          <p className="sub">Penerima membuat kode baru setiap kali mulai.</p>
          <div className="actions"><button className="primary" onClick={start}><LuDownload />Mulai menerima</button></div>
        </> : <>
          <p className="sub">Masukkan di perangkat pengirim:</p>
          <p className="code">{receiving.code}</p>
          <h2>Alamat perangkat ini</h2>
          {ips.length ? <ul>{ips.map(i => <li className="row" key={i}>{i}</li>)}</ul> : <p className="bad">Tidak ada jaringan. Sambungkan Wi-Fi, kabel LAN, atau USB tethering.</p>}
          <p className="sub">Disimpan di {receiving.folder}. Jika Windows Firewall bertanya, izinkan untuk jaringan Private dan Public.</p>
          <div className="actions"><button onClick={() => invoke<string[]>("addresses").then(setIps)}>Segarkan alamat</button><button onClick={stop}>Berhenti menerima</button></div>
        </>}
        {incoming && <div className="empty" role="alertdialog">
          <h3>{incoming.count} file ({size(incoming.size)}) dari {incoming.from}</h3>
          <p>{incoming.files.join(", ")}{incoming.count > incoming.files.length ? ", ..." : ""}</p>
          <div className="actions"><button className="primary" onClick={() => answer(true)}>Terima</button><button onClick={() => answer(false)}>Tolak</button></div>
        </div>}
        {status}
      </>}
      {page === "devices" && <Empty icon={<LuMonitorSmartphone />} title="Pencarian otomatis belum ada">Untuk sekarang, hubungkan lewat alamat IP dan kode di halaman Kirim.</Empty>}
      {page === "history" && <Empty icon={<LuHistory />} title="Riwayat kosong">Transfer yang sudah dilakukan akan tercatat di sini.</Empty>}
      {page === "settings" && <>
        <h2>Tampilan</h2>
        <div className="actions">{[["system", "Ikuti sistem"], ["light", "Terang"], ["dark", "Gelap"]].map(([v, l]) =>
          <button key={v} className={theme === v ? "primary" : ""} aria-pressed={theme === v} onClick={() => setTheme(v)}>{l}</button>)}</div>
        <h2>Tentang</h2><p>Warp 0.2.0 (pengembangan)<br /><span className="sub">Developer: Findxstd</span></p>
      </>}
    </main>
  </div>;
}
