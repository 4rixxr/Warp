import { useEffect, useState, type ReactNode } from "react";
import { invoke, isTauri } from "@tauri-apps/api/core";
import { listen } from "@tauri-apps/api/event";
import { getCurrentWebview } from "@tauri-apps/api/webview";
import { open } from "@tauri-apps/plugin-dialog";
import { LuHouse, LuSend, LuDownload, LuMonitorSmartphone, LuHistory, LuSettings, LuFile, LuFolderOpen, LuUpload, LuX, LuLock, LuQrCode } from "react-icons/lu";
import icon from "./icon.svg";
import { QrImage, QrScanner } from "./Qr";
import { LANGS, readLang, saveLang, translator, type Lang } from "./i18n";

type Page = "home" | "send" | "receive" | "devices" | "history" | "settings";
type Item = { path: string; name: string; size: number; count: number };
type Incoming = { from: string; files: string[]; count: number; size: number };
type Bench = { mbps: number; seconds: number; bytes: number; chunk: number };
type Target = { id: string; name: string; address: string; code: string };
type Moving = { id: string; done: number; total: number; speed: number; eta: number | null };
type Done = { id: string; ok: boolean; message: string };
type Receiving = { code: string; port: number; folder: string; link: string };
type Device = { id: string; name: string; os: string; address: string };
const NAV = [["home", LuHouse], ["send", LuSend], ["receive", LuDownload], ["devices", LuMonitorSmartphone], ["history", LuHistory], ["settings", LuSettings]] as const;
const size = (n: number) => { const u = ["B", "KB", "MB", "GB", "TB"]; const i = n ? Math.min(4, Math.floor(Math.log(n) / Math.log(1024))) : 0; return `${(n / 1024 ** i).toFixed(i ? 1 : 0)} ${u[i]}`; };
const readTheme = () => { try { return localStorage.getItem("warp.theme") ?? "system"; } catch { return "system"; } };

const Empty = ({ icon, title, children }: { icon: ReactNode; title: string; children: ReactNode }) =>
  <div className="empty">{icon}<h3>{title}</h3><p>{children}</p></div>;

export default function App() {
  const [lang, setLang] = useState<Lang | null>(readLang);
  const t = translator(lang ?? "id");
  const [page, setPage] = useState<Page>("home");
  const [items, setItems] = useState<Item[]>([]);
  const [error, setError] = useState("");
  const [theme, setTheme] = useState(readTheme);
  const [name, setName] = useState("Komputer ini");
  const [targets, setTargets] = useState<Target[]>([]);
  const [manual, setManual] = useState({ address: "", code: "" });
  const [receiving, setReceiving] = useState<Receiving | null>(null);
  const [ips, setIps] = useState<string[]>([]);
  const [incoming, setIncoming] = useState<Incoming | null>(null);
  const [moves, setMoves] = useState<Record<string, Moving>>({});
  const [results, setResults] = useState<Record<string, Done>>({});
  const [busy, setBusy] = useState(false);
  const [bench, setBench] = useState<Bench | null>(null);
  const [found, setFound] = useState<Device[]>([]);
  const [scanning, setScanning] = useState(false);

  useEffect(() => {
    document.documentElement.dataset.theme = theme;
    try { localStorage.setItem("warp.theme", theme); } catch { /* penyimpanan tidak tersedia */ }
  }, [theme]);
  useEffect(() => { document.documentElement.lang = lang ?? "id"; }, [lang]);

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
    invoke<Device[]>("devices").then(setFound).catch(() => {});
    const stops = [
      listen<Device[]>("devices", e => setFound(e.payload)),
      listen<Incoming>("incoming", e => { setIncoming(e.payload); setResults(r => { const { terima, ...rest } = r; return rest; }); setPage("receive"); }),
      listen<Moving>("progress", e => { setIncoming(null); setBusy(true); setMoves(m => ({ ...m, [e.payload.id]: e.payload })); }),
      listen<Done>("finished", e => {
        setIncoming(null); setResults(r => ({ ...r, [e.payload.id]: e.payload }));
        setMoves(m => { const { [e.payload.id]: _, ...rest } = m; if (!Object.keys(rest).length) setBusy(false); return rest; });
      }),
      listen<Bench>("benchmark", e => setBench(e.payload)),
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
  const ready = targets.filter(x => x.code.trim());
  const run = async (command: "send_files" | "benchmark", chosen: Target[]) => {
    setError(""); setResults({}); setBench(null); setBusy(true);
    const wire = chosen.map(({ id, address, code }) => ({ id, address, code }));
    try { await invoke(command, command === "send_files" ? { targets: wire, paths: items.map(i => i.path) } : { target: wire[0] }); }
    catch (e) { setBusy(false); setError(String(e)); }
  };
  const answer = (accept: boolean) => { setIncoming(null); if (accept) setBusy(true); invoke("respond", { accept }); };
  const upsert = (x: Target) => { setTargets(old => [...old.filter(o => o.id !== x.id), x].slice(-8)); setPage("send"); };
  const choose = (d: Device) => upsert({ id: d.id, name: d.name, address: d.address, code: targets.find(o => o.id === d.id)?.code ?? "" });
  const scanned = async (text: string) => {
    const target = await invoke<{ id: string; address: string; code: string } | null>("parse_pair", { link: text });
    if (!target) return false;
    upsert({ id: target.id, name: target.address.split(",")[0], address: target.address, code: target.code }); setScanning(false);
    return true;
  };
  const addManual = () => {
    const address = manual.address.trim(), code = manual.code.trim();
    if (!address) return;
    upsert({ id: address, name: address, address, code }); setManual({ address: "", code: "" });
  };
  const setCode = (id: string, code: string) => setTargets(old => old.map(x => x.id === id ? { ...x, code: code.toUpperCase() } : x));

  const deviceList = found.length ? <ul>{found.map(d => <li className="row" key={d.id}>
    <span className="thumb"><LuMonitorSmartphone /></span><span className="path">{d.name}</span><span className="sub">{d.os}</span>
    <button onClick={() => choose(d)}>{t("choose")}</button></li>)}</ul>
    : <p className="sub">{t("noDevice")}</p>;
  const total = items.reduce((s, i) => s + i.size, 0);
  const line = (m: Moving) => `${size(m.done)} / ${size(m.total)} · ${size(m.speed)}/s${m.eta != null ? ` · ${t("left")} ${m.eta}s` : ""}`;
  const progress = (id: string) => moves[id] && <>
    <progress max={moves[id].total || 1} value={moves[id].done} /><span className="sub">{line(moves[id])}</span></>;
  const result = (id: string) => results[id] && <p role="status" className={results[id].ok ? "ok" : "bad"}>{results[id].message}</p>;
  const status = <>
    {busy && !Object.keys(moves).length && <p className="sub" aria-live="polite">{t("connecting")}</p>}
    {busy && <div className="actions"><button onClick={() => invoke("cancel_transfer")}>{t("cancel")}</button></div>}
    {error && <p role="alert" className="bad">{error}</p>}
  </>;
  const title = t(page);

  if (!lang) return <div className="app"><main className="empty" role="dialog" aria-label="Language">
    <img src={icon} alt="" width={64} height={64} />
    <h1>Warp</h1><h3>{translator("id")("pickLang")} · {translator("en")("pickLang")}</h3>
    <div className="actions">{LANGS.map(([code, label]) => <button key={code} className="primary" onClick={() => { saveLang(code); setLang(code); }}>{label}</button>)}</div>
    <p className="sub">{translator("id")("pickLangNote")} / {translator("en")("pickLangNote")}</p>
  </main></div>;

  return <div className="app" onDragOver={e => e.preventDefault()} onDrop={e => e.preventDefault()}>
    <header>
      <div className="brand"><img src={icon} alt="" />Warp</div>
      <div className="status"><LuLock />{receiving ? t("ready") : t("secure")}</div>
      <button className="ghost" aria-label={t("settings")} onClick={() => setPage("settings")}><LuSettings /></button>
    </header>
    <nav>{NAV.map(([id, Icon]) => <button key={id} className={page === id ? "on" : ""} onClick={() => setPage(id)}><Icon />{t(id)}</button>)}</nav>
    <main>
      <h1>{page === "home" ? name : title}</h1>
      {page === "home" && <>
        <p className="sub">{t("tagline")}</p>
        <div className="actions">
          <button className="primary" onClick={() => setPage("send")}><LuSend />{t("sendFile")}</button>
          <button onClick={() => setPage("receive")}><LuDownload />{t("receiveFile")}</button>
        </div>
        <h2>{t("available")}</h2>{deviceList}
        <h2>{t("transfer")}</h2>{busy || Object.keys(results).length ? status : <p className="sub">{t("noTransfer")}</p>}
      </>}
      {page === "send" && <>
        <div className="drop">
          <LuUpload /><h3>{t("drop")}</h3>
          <div className="actions">
            <button onClick={() => pick(false)}><LuFile />{t("pickFile")}</button>
            <button onClick={() => pick(true)}><LuFolderOpen />{t("pickFolder")}</button>
          </div>
        </div>
        {items.length > 0 && <>
          <div className="row head"><b>{items.reduce((s, i) => s + i.count, 0)} file · {size(total)}</b><button className="ghost" onClick={() => setItems([])}>{t("clearAll")}</button></div>
          <ul>{items.map(i => <li className="row" key={i.path}>
            <span className="thumb"><LuFile /></span><span className="path">{i.name}</span><span className="sub">{size(i.size)}</span>
            <button className="ghost" aria-label={`${t("remove")} ${i.name}`} onClick={() => setItems(items.filter(x => x.path !== i.path))}><LuX /></button></li>)}</ul>
        </>}
        <h2>{t("targets")}</h2>
        {targets.length > 0 && <ul>{targets.map(x => <li className="row" key={x.id}>
          <span className="thumb"><LuMonitorSmartphone /></span><span className="path">{x.name}</span>
          <input aria-label={`${t("codeFor")} ${x.name}`} placeholder={t("codePlaceholder")} value={x.code} onChange={e => setCode(x.id, e.target.value)} />
          <button disabled={busy || !x.code.trim()} onClick={() => run("benchmark", [x])}>{t("test")}</button>
          <button className="ghost" aria-label={`${t("remove")} ${x.name}`} onClick={() => setTargets(targets.filter(o => o.id !== x.id))}><LuX /></button>
          <div>{progress(x.id)}{result(x.id)}</div></li>)}</ul>}
        {deviceList}
        <div className="actions"><button onClick={() => setScanning(true)}><LuQrCode />{t("scanQr")}</button></div>
        {scanning && <QrScanner onText={scanned} onClose={() => setScanning(false)} />}
        <div className="actions">
          <input aria-label="IP" placeholder={t("addrPlaceholder")} value={manual.address} onChange={e => setManual({ ...manual, address: e.target.value })} />
          <input aria-label="Code" placeholder={t("codePlaceholder")} value={manual.code} onChange={e => setManual({ ...manual, code: e.target.value.toUpperCase() })} />
          <button onClick={addManual}>{t("add")}</button>
        </div>
        <p className="sub">{t("targetHint")}</p>
        {bench && <p role="status" className="ok">{t("benchTitle")}: {bench.mbps.toFixed(1)} Mbit/s ({(bench.mbps / 8).toFixed(1)} MB/s), {bench.seconds.toFixed(1)}s, {Math.round(bench.chunk / 1024)} KB</p>}
        <div className="actions">
          <button className="primary" disabled={busy || !items.length || !ready.length} onClick={() => run("send_files", ready)}>
            <LuSend />{t("sendTo")} {ready.length} {t("devicesCount")}</button>
        </div>
        {status}
      </>}
      {page === "receive" && <>
        {!receiving ? <>
          <p className="sub">{t("receiveHint")}</p>
          <div className="actions"><button className="primary" onClick={start}><LuDownload />{t("startReceiving")}</button></div>
        </> : <>
          <p className="sub">{t("scanHint")}</p>
          <QrImage text={receiving.link} />
          <p className="code">{receiving.code}</p>
          <h2>{t("thisAddr")}</h2>
          {ips.length ? <ul>{ips.map(i => <li className="row" key={i}>{i}</li>)}</ul> : <p className="bad">{t("noNet")}</p>}
          <p className="sub">{t("savedIn")} {receiving.folder}. {t("firewall")}</p>
          <div className="actions"><button onClick={() => invoke<string[]>("addresses").then(setIps)}>{t("refresh")}</button><button onClick={stop}>{t("stopReceiving")}</button></div>
        </>}
        {incoming && <div className="empty" role="alertdialog">
          <h3>{incoming.count} file ({size(incoming.size)}) · {incoming.from}</h3>
          <p>{incoming.files.join(", ")}{incoming.count > incoming.files.length ? ", ..." : ""}</p>
          <div className="actions"><button className="primary" onClick={() => answer(true)}>{t("accept")}</button><button onClick={() => answer(false)}>{t("reject")}</button></div>
        </div>}
        {progress("terima")}{result("terima")}{status}
      </>}
      {page === "devices" && <>{deviceList}<p className="sub">{t("devicesNote")}</p></>}
      {page === "history" && <Empty icon={<LuHistory />} title={t("historyEmpty")}>{t("historyNote")}</Empty>}
      {page === "settings" && <>
        <h2>{t("language")}</h2>
        <div className="actions">{LANGS.map(([code, label]) =>
          <button key={code} className={lang === code ? "primary" : ""} aria-pressed={lang === code} onClick={() => { saveLang(code); setLang(code); }}>{label}</button>)}</div>
        <h2>{t("appearance")}</h2>
        <div className="actions">{[["system", t("system")], ["light", t("light")], ["dark", t("dark")]].map(([v, l]) =>
          <button key={v} className={theme === v ? "primary" : ""} aria-pressed={theme === v} onClick={() => setTheme(v)}>{l}</button>)}</div>
        <h2>{t("engine")}</h2><p className="sub">{t("engineNote")}</p><p className="sub">{t("benchNote")}</p>
        <h2>{t("about")}</h2><p>Warp 0.5.0 (dev)<br /><span className="sub">Developer: Findxstd</span></p>
      </>}
    </main>
  </div>;
}
