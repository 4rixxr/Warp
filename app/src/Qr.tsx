import { useEffect, useRef, useState } from "react";
import QRCode from "qrcode";
import jsQR from "jsqr";

export function QrImage({ text }: { text: string }) {
  const [url, setUrl] = useState("");
  useEffect(() => { QRCode.toDataURL(text, { width: 240, margin: 2 }).then(setUrl).catch(() => setUrl("")); }, [text]);
  return url ? <img className="qr" src={url} alt="QR pairing" width={240} height={240} /> : null;
}

/** `onText` mengembalikan true bila isi QR diterima. */
export function QrScanner({ onText, onClose }: { onText: (text: string) => Promise<boolean>; onClose: () => void }) {
  const video = useRef<HTMLVideoElement>(null);
  const [note, setNote] = useState("Arahkan kamera ke QR di layar penerima.");
  useEffect(() => {
    let stream: MediaStream | undefined, timer: number | undefined, closed = false;
    const canvas = document.createElement("canvas");
    const scan = async () => {
      const v = video.current;
      if (closed || !v) return;
      if (v.videoWidth) {
        canvas.width = v.videoWidth; canvas.height = v.videoHeight;
        const context = canvas.getContext("2d", { willReadFrequently: true })!;
        context.drawImage(v, 0, 0);
        const image = context.getImageData(0, 0, canvas.width, canvas.height);
        const found = jsQR(image.data, image.width, image.height);
        if (found) {
          if (await onText(found.data)) return;
          setNote("QR itu bukan kode pairing Warp.");
        }
      }
      timer = window.setTimeout(scan, 250);
    };
    navigator.mediaDevices.getUserMedia({ video: true }).then(s => {
      if (closed) { s.getTracks().forEach(t => t.stop()); return; }
      stream = s;
      video.current!.srcObject = s;
      video.current!.play().then(scan).catch(() => setNote("Kamera tidak bisa diputar."));
    }).catch(() => setNote("Kamera tidak tersedia atau izinnya ditolak. Isi alamat dan kode secara manual."));
    return () => { closed = true; window.clearTimeout(timer); stream?.getTracks().forEach(t => t.stop()); };
  }, []);
  return <div className="empty"><video ref={video} muted playsInline /><p>{note}</p><div className="actions"><button onClick={onClose}>Tutup kamera</button></div></div>;
}
