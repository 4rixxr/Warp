import { useEffect, useRef, useState, type DragEvent, type ReactNode } from "react";
import { invoke, isTauri } from "@tauri-apps/api/core";
import { LuHouse, LuSend, LuDownload, LuMonitorSmartphone, LuHistory, LuSettings, LuFile, LuFolderOpen, LuUpload, LuX, LuWifiOff } from "react-icons/lu";
import icon from "./icon.svg";

type Page = "home" | "send" | "receive" | "devices" | "history" | "settings";
type Item = { path: string; file: File };
const NAV = [["home", "Beranda", LuHouse], ["send", "Kirim", LuSend], ["receive", "Terima", LuDownload],
  ["devices", "Perangkat", LuMonitorSmartphone], ["history", "Riwayat", LuHistory], ["settings", "Pengaturan", LuSettings]] as const;
const NOT_READY = "Jaringan belum diaktifkan di versi pengembangan ini. Enkripsi dan pairing harus selesai lebih dulu.";

const size = (n: number) => { const u = ["B", "KB", "MB", "GB", "TB"]; const i = n ? Math.min(4, Math.floor(Math.log(n) / Math.log(1024))) : 0; return `${(n / 1024 ** i).toFixed(i ? 1 : 0)} ${u[i]}`; };
const readTheme = () => { try { return localStorage.getItem("warp.theme") ?? "system"; } catch { return "system"; } };

async function walk(e: FileSystemEntry, out: Item[]): Promise<void> {
  if (e.isFile) {
    const file = await new Promise<File>((ok, no) => (e as FileSystemFileEntry).file(ok, no));
    out.push({ path: e.fullPath.slice(1), file });
  } else {
    const reader = (e as FileSystemDirectoryEntry).createReader();
    for (;;) {
      const batch = await new Promise<FileSystemEntry[]>((ok, no) => reader.readEntries(ok, no));
      if (!batch.length) break;
      for (const child of batch) await walk(child, out);
    }
  }
}

function Thumb({ file }: { file: File }) {
  const [url, setUrl] = useState("");
  useEffect(() => {
    if (!/^image\/(png|jpe?g|gif|webp)$/.test(file.type)) return;
    const u = URL.createObjectURL(file); setUrl(u);
    return () => URL.revokeObjectURL(u);
  }, [file]);
  return <span className="thumb">{url ? <img src={url} alt="" /> : <LuFile />}</span>;
}

const Empty = ({ icon, title, children }: { icon: ReactNode; title: string; children: ReactNode }) =>
  <div className="empty">{icon}<h3>{title}</h3><p>{children}</p></div>;

export default function App() {
  const [page, setPage] = useState<Page>("home");
  const [items, setItems] = useState<Item[]>([]);
  const [over, setOver] = useState(false);
  const [error, setError] = useState("");
  const [theme, setTheme] = useState(readTheme);
  const [name, setName] = useState("Komputer ini");
  const files = useRef<HTMLInputElement>(null), folder = useRef<HTMLInputElement>(null);

  useEffect(() => {
    document.documentElement.dataset.theme = theme;
    try { localStorage.setItem("warp.theme", theme); } catch { /* penyimpanan tidak tersedia */ }
  }, [theme]);
  useEffect(() => { if (isTauri()) invoke<string>("device_name").then(setName).catch(() => {}); }, []);

  const add = (more: Item[]) => setItems(old => [...new Map([...old, ...more].map(i => [`${i.path}|${i.file.size}|${i.file.lastModified}`, i])).values()]);
  const pick = (l: FileList | null) => add([...(l ?? [])].map(file => ({ path: file.webkitRelativePath || file.name, file })));
  const drop = async (e: DragEvent) => {
    e.preventDefault(); setOver(false); setError("");
    const entries = [...e.dataTransfer.items].map(i => i.webkitGetAsEntry()).filter((x): x is FileSystemEntry => !!x);
    try { const out: Item[] = []; for (const x of entries) await walk(x, out); add(out); }
    catch { setError("Sebagian item tidak bisa dibaca."); }
  };
  const total = items.reduce((s, i) => s + i.file.size, 0);
  const title = NAV.find(n => n[0] === page)![1];

  return <div className="app" onDragOver={e => e.preventDefault()} onDrop={e => e.preventDefault()}>
    <header>
      <div className="brand"><img src={icon} alt="" />Warp</div>
      <div className="status"><LuWifiOff />Jaringan nonaktif</div>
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
        <h2>Perangkat tersedia</h2><Empty icon={<LuMonitorSmartphone />} title="Belum ada perangkat">{NOT_READY}</Empty>
        <h2>Transfer terakhir</h2><p className="sub">Belum ada transfer.</p>
      </>}
      {page === "send" && <>
        <div className={over ? "drop over" : "drop"} onDragOver={e => { e.preventDefault(); setOver(true); }} onDragLeave={e => { if (!e.currentTarget.contains(e.relatedTarget as Node | null)) setOver(false); }} onDrop={drop}>
          <LuUpload /><h3>Tarik file atau folder ke sini</h3>
          <div className="actions">
            <button onClick={() => files.current!.click()}><LuFile />Pilih file</button>
            <button onClick={() => folder.current!.click()}><LuFolderOpen />Pilih folder</button>
          </div>
          <input ref={files} type="file" multiple hidden onChange={e => { pick(e.target.files); e.target.value = ""; }} />
          <input ref={folder} type="file" hidden {...{ webkitdirectory: "" }} onChange={e => { pick(e.target.files); e.target.value = ""; }} />
        </div>
        {error && <p role="alert">{error}</p>}
        {items.length > 0 && <>
          <div className="row head"><b>{items.length} file · {size(total)}</b><button className="ghost" onClick={() => setItems([])}>Hapus semua</button></div>
          <ul>{items.slice(0, 200).map((i, n) => <li className="row" key={`${i.path}|${i.file.size}|${i.file.lastModified}`}>
            <Thumb file={i.file} /><span className="path">{i.path}</span><span className="sub">{size(i.file.size)}</span>
            <button className="ghost" aria-label={`Hapus ${i.path}`} onClick={() => setItems(items.filter((_, k) => k !== n))}><LuX /></button></li>)}</ul>
          {items.length > 200 && <p className="sub">dan {items.length - 200} file lainnya</p>}
        </>}
        <h2>Perangkat tujuan</h2><p className="sub">{NOT_READY}</p>
      </>}
      {page === "receive" && <Empty icon={<LuDownload />} title="Penerimaan belum tersedia">{NOT_READY}</Empty>}
      {page === "devices" && <Empty icon={<LuMonitorSmartphone />} title="Belum ada perangkat">{NOT_READY}</Empty>}
      {page === "history" && <Empty icon={<LuHistory />} title="Riwayat kosong">Transfer yang sudah dilakukan akan tercatat di sini.</Empty>}
      {page === "settings" && <>
        <h2>Tampilan</h2>
        <div className="actions">{[["system", "Ikuti sistem"], ["light", "Terang"], ["dark", "Gelap"]].map(([v, l]) =>
          <button key={v} className={theme === v ? "primary" : ""} aria-pressed={theme === v} onClick={() => setTheme(v)}>{l}</button>)}</div>
        <h2>Tentang</h2><p>Warp 0.1.0 (pengembangan)<br /><span className="sub">Developer: Findxstd</span></p>
      </>}
    </main>
  </div>;
}
