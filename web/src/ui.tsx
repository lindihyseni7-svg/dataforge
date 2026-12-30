import { useEffect, useId, useRef, type ReactNode } from "react";
import { Link } from "react-router";

export const useTitle = (title: string) => useEffect(() => { document.title = title === "" ? "DataForge" : `${title} – DataForge`; }, [title]);

export const Logo = () => <Link to="/" className="logo">Data<s>Forge</s></Link>;

export const Wrong = ({ problem }: { problem: Error | null | undefined }) => problem ? <p role="alert" className="wrong">{problem.message}</p> : null;

export const Loading = () => <p role="status" className="loading">Reading…</p>;

export function Input({ label, hint, ...rest }: { label: string; hint?: string } & React.ComponentProps<"input">) {
  const id = useId();
  return <p className="field"><label htmlFor={id}>{label}</label><input id={id} aria-describedby={hint ? `${id}-hint` : undefined} {...rest} />{hint && <small id={`${id}-hint`}>{hint}</small>}</p>;
}

export function Select({ label, options, hideLabel = false, onPick, ...rest }: { label: string; options: readonly (readonly [string, string])[]; hideLabel?: boolean; onPick: (value: string) => void } & Omit<React.ComponentProps<"select">, "onChange">) {
  const id = useId();
  return <p className="field"><label htmlFor={id} className={hideLabel ? "hidden" : undefined}>{label}</label><select id={id} onChange={(event) => onPick(event.target.value)} {...rest}>{options.map(([value, text]) => <option key={value} value={value}>{text}</option>)}</select></p>;
}

export function Ask({ open, title, children, action, isBusy, onYes, onClose }: { open: boolean; title: string; children: ReactNode; action: string; isBusy: boolean; onYes: () => void; onClose: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null);
  const id = useId();
  useEffect(() => { if (open) dialog.current?.showModal(); else dialog.current?.close(); }, [open]);
  return (
    <dialog ref={dialog} aria-labelledby={id} onClose={onClose}>
      <h2 id={id}>{title}</h2>
      {children}
      <p className="row"><button type="button" className="danger" disabled={isBusy} onClick={onYes}>{action}</button><button type="button" className="plain" onClick={onClose}>Keep it</button></p>
    </dialog>
  );
}

export const Footer = () => <footer className="foot"><p>Built by <a href="https://arlindhyseni.online">Arlind Hyseni</a></p><p><a href="/api/description">API description</a></p></footer>;
