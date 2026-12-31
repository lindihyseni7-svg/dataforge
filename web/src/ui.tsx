import { AlertTriangle } from "lucide-react";
import { useEffect, useId, useRef, type ReactNode } from "react";
import { Link } from "react-router";
import type { Score } from "./api";
import { grade } from "./words";

export const useTitle = (title: string) => useEffect(() => { document.title = title === "" ? "DataForge" : `${title} – DataForge`; }, [title]);

export const Logo = () => (
  <Link to="/" className="logo"><svg viewBox="0 0 26 20" aria-hidden="true"><path d="M1 7h22c0 4-3 6-7 6v2l4 4H7l4-4v-2C5 13 1 11 1 7Z" fill="currentColor" /><rect x="10" y="1" width="14" height="4" rx="1" className="logo-hot" /></svg>DataForge</Link>
);

export const Wrong = ({ problem }: { problem: Error | null | undefined }) => problem ? <p role="alert" className="wrong"><AlertTriangle aria-hidden="true" size={18} />{problem.message}</p> : null;

/** Grey bars in the shape of what comes, so the page doesn't jump. */
export const Loading = ({ rows = 4 }: { rows?: number }) => <div role="status" className="loading"><span className="hidden">Loading</span>{Array.from({ length: rows }, (_, index) => <i key={index} />)}</div>;

export const Empty = ({ title, children }: { title: string; children: ReactNode }) => <div className="empty"><h2>{title}</h2>{children}</div>;

export function Input({ label, hint, ...rest }: { label: string; hint?: string } & React.ComponentProps<"input">) {
  const id = useId();
  return <p className="field"><label htmlFor={id}>{label}</label><input id={id} aria-describedby={hint ? `${id}-hint` : undefined} {...rest} />{hint && <small id={`${id}-hint`}>{hint}</small>}</p>;
}

export function Area({ label, hint, ...rest }: { label: string; hint?: string } & React.ComponentProps<"textarea">) {
  const id = useId();
  return <p className="field"><label htmlFor={id}>{label}</label><textarea id={id} aria-describedby={hint ? `${id}-hint` : undefined} {...rest} />{hint && <small id={`${id}-hint`}>{hint}</small>}</p>;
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

/** Hot steel changes its color while it gets ready: first orange, then straw, violet and blue. A score runs along the same colors. */
export function Temper({ before, after, size = "small" }: { before: number | null; after?: number | null; size?: "small" | "big" }) {
  const now = after ?? before;
  if (now === null) return null;
  return (
    <div className={`temper ${size}`} role="img" aria-label={after != null && before !== null ? `Quality ${after} of 100, the file had ${before}` : `Quality ${now} of 100`}>
      <strong>{now}</strong>
      <span className="temper-bar"><i style={{ width: `${now}%` }}><b style={{ width: `${now > 0 ? 10000 / now : 100}%` }} /></i>{after != null && before !== null && before !== after && <u style={{ left: `${before}%` }} />}</span>
      {size === "big" && <em>{grade(now)}</em>}
    </div>
  );
}

const parts: [keyof Omit<Score, "score">, string, string, number][] = [["complete", "Complete", "cells that have a value", 30], ["correct", "Correct", "values that fit their column", 30], ["unique", "Unique", "rows that are there only once", 20], ["even", "Even", "values written like the others", 20]];

export function ScoreParts({ score, after }: { score: Score; after?: Score | null }) {
  const show = (part: number) => `${Math.floor(part * 1000) / 10}%`;
  return (
    <dl className="parts">{parts.map(([key, name, about, most]) => (
      <div key={key}><dt>{name}<small>{about}, up to {most} points</small></dt><dd><b>{show((after ?? score)[key])}</b>{after && <small>{show(score[key])} in the file</small>}<span><i style={{ width: `${(after ?? score)[key] * 100}%` }} /></span></dd></div>
    ))}</dl>
  );
}

export const Footer = () => <footer className="foot"><p>Built by <a href="https://arlindhyseni.online">Arlind Hyseni</a></p><p><Link to="/photos">Photos</Link><a href="https://github.com/lindihyseni7-svg/dataforge">Code</a><a href="/api/description">API description</a></p></footer>;
