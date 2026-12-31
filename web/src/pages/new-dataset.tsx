import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect, useState } from "react";
import { useNavigate, useSearchParams } from "react-router";
import { call, type Detail, type Item, type SourceKind } from "../api";
import { sourceIcons } from "../canvas";
import { Area, Input, Select, useTitle, Wrong } from "../ui";

const kinds: [SourceKind, string, string][] = [
  ["FILE", "A file", "Excel, CSV, JSON, XML, HTML, ZIP"], ["PASTE", "Pasted text", "Copy cells from Excel or a page"], ["ADDRESS", "A web address", "Also Google Sheets and GitHub"], ["API", "An API", "JSON with pages and a key"],
  ["DATABASE", "A PostgreSQL database", "Reads one table, never writes"], ["JOIN", "Two of your datasets", "Put side by side by a column"], ["SAMPLE", "An example", "Made-up files to try"],
];
type About = { samples: { key: string; name: string; file: string; about: string }[]; keepsSecrets: boolean };
const nameOf = (text: string) => text.replace(/\.\w+(\.gz)?$/, "").replace(/[-_]+/g, " ").slice(0, 80);

export function NewDataset() {
  useTitle("Add data");
  const [search, setSearch] = useSearchParams();
  const kind = (kinds.find(([key]) => key === search.get("from")) ?? kinds[0]!)[0];
  const [file, setFile] = useState<File | null>(null);
  const [isOver, setIsOver] = useState(false);
  const navigate = useNavigate();
  const client = useQueryClient();
  const send = useMutation({
    mutationFn: ({ path, body }: { path: string; body: unknown }) => call<{ id: string }>("POST", `/datasets/${path}`, body),
    onSuccess: ({ id }) => { void client.invalidateQueries({ queryKey: ["datasets"] }); void navigate(`/desk/${id}/check`); },
  });
  // A file can be dropped anywhere on the page.
  useEffect(() => {
    const over = (event: DragEvent) => { if (event.dataTransfer?.types.includes("Files")) { event.preventDefault(); setIsOver(true); } };
    const leave = (event: DragEvent) => { if (!event.relatedTarget) setIsOver(false); };
    const drop = (event: DragEvent) => { event.preventDefault(); setIsOver(false); const dropped = event.dataTransfer?.files[0]; if (dropped) { setFile(dropped); setSearch({ from: "FILE" }, { replace: true }); } };
    window.addEventListener("dragover", over); window.addEventListener("dragleave", leave); window.addEventListener("drop", drop);
    return () => { window.removeEventListener("dragover", over); window.removeEventListener("dragleave", leave); window.removeEventListener("drop", drop); };
  }, [setSearch]);
  const pick = (next: SourceKind) => { send.reset(); setSearch({ from: next }, { replace: true }); };
  const props = { isBusy: send.isPending, onSend: (path: string, body: unknown) => send.mutate({ path, body }) };
  return (
    <div className="new">
      <h1>Add data</h1>
      <div className="new-parts">
        <fieldset className="kinds-of"><legend className="hidden">Where is it?</legend>{kinds.map(([key, name, text]) => { const Icon = sourceIcons[key]; return <label key={key}><input type="radio" name="kind" checked={kind === key} onChange={() => pick(key)} /><Icon aria-hidden="true" size={22} /><span><strong>{name}</strong><small>{text}</small></span></label>; })}</fieldset>
        <section aria-label="Details" className="new-form">
          {kind === "FILE" ? <FromFile key={file?.name} file={file} isOver={isOver} onFile={setFile} {...props} /> : kind === "PASTE" ? <Paste {...props} /> : kind === "ADDRESS" ? <Address {...props} /> : kind === "API" ? <Api {...props} /> : kind === "DATABASE" ? <Database {...props} /> : kind === "JOIN" ? <Join {...props} /> : <Samples {...props} />}
          <Wrong problem={send.error} />
        </section>
      </div>
    </div>
  );
}

type Props = { isBusy: boolean; onSend: (path: string, body: unknown) => void };
const Send = ({ isBusy, disabled = false }: { isBusy: boolean; disabled?: boolean }) => <button type="submit" disabled={isBusy || disabled}>{isBusy ? "Reading…" : "Read and check"}</button>;
const useSecrets = () => useQuery({ queryKey: ["sources"], queryFn: () => call<About>("GET", "/sources"), staleTime: Infinity }).data;

function FromFile({ file, isOver, onFile, isBusy, onSend }: Props & { file: File | null; isOver: boolean; onFile: (file: File) => void }) {
  const [name, setName] = useState(file ? nameOf(file.name) : "");
  const isBig = (file?.size ?? 0) > 5 * 1024 * 1024;
  return (
    <form onSubmit={(event) => { event.preventDefault(); if (!file) return; const form = new FormData(); form.set("name", name); form.set("file", file); onSend("file", form); }}>
      <label className={isOver ? "drop over" : "drop"}>
        <strong>{file ? file.name : isOver ? "Let it go" : "Drop a file here"}</strong>
        <span>{file ? "Click to choose another one" : "or click to choose one, up to 5 MB and 100,000 rows"}</span>
        <input type="file" accept=".csv,.tsv,.txt,.xlsx,.json,.jsonl,.ndjson,.geojson,.xml,.html,.zip,.gz" onChange={(event) => { const chosen = event.target.files?.[0]; if (chosen) onFile(chosen); }} />
      </label>
      {isBig && <p role="alert" className="wrong">The file has more than 5 MB. Pack it as a ZIP, or split it.</p>}
      {file && <Input label="Name" value={name} required maxLength={80} onChange={(event) => setName(event.target.value)} />}
      <Send isBusy={isBusy} disabled={!file || isBig} />
    </form>
  );
}

function Paste({ isBusy, onSend }: Props) {
  const [text, setText] = useState("");
  const rows = text.split("\n").filter((line) => line.trim()).length;
  return (
    <form onSubmit={(event) => { event.preventDefault(); onSend("text", { name: new FormData(event.currentTarget).get("name"), text }); }}>
      <Area label="The table" rows={10} required maxLength={2_000_000} value={text} placeholder={"City\tPeople\nPeja\t12\nPrizren\t18"} className="code" hint={rows > 1 ? `${rows - 1} rows below the names` : "The first row has the names of the columns. JSON works too."} onChange={(event) => setText(event.target.value)} />
      <Input label="Name" name="name" required maxLength={80} />
      <Send isBusy={isBusy} />
    </form>
  );
}

const Address = ({ isBusy, onSend }: Props) => (
  <form onSubmit={(event) => { event.preventDefault(); onSend("address", Object.fromEntries(new FormData(event.currentTarget))); }}>
    <Input label="Address" name="address" type="url" placeholder="https://" required maxLength={2000} hint="A file, a page with a table, a file on GitHub, or a Google Sheet that everybody with the link can see." />
    <Input label="Name" name="name" required maxLength={80} />
    <Send isBusy={isBusy} />
  </form>
);

function Api({ isBusy, onSend }: Props) {
  const about = useSecrets();
  const [key, setKey] = useState("none");
  return (
    <form onSubmit={(event) => { event.preventDefault(); const { name, address, secret, header, pageBy } = Object.fromEntries(new FormData(event.currentTarget)) as Record<string, string>; onSend("api", { name, address, pageBy: pageBy?.trim() || null, header: key === "none" ? null : key === "bearer" ? "Authorization" : header, secret: key === "none" ? null : key === "bearer" ? `Bearer ${secret}` : secret }); }}>
      <Input label="Address of the list" name="address" type="url" placeholder="https://api.example.com/orders" required maxLength={2000} />
      <Select label="Key" value={key} options={[["none", "It needs no key"], ["bearer", "A token (Bearer)"], ["header", "A key in a header"]]} onPick={setKey} />
      {key === "header" && <Input label="Name of the header" name="header" required pattern="[A-Za-z0-9\-]+" maxLength={60} placeholder="X-Api-Key" />}
      {key !== "none" && <Input label={key === "bearer" ? "Token" : "Key"} name="secret" type="password" autoComplete="off" required maxLength={3900} hint={about?.keepsSecrets ? "It is saved encrypted, and nobody can read it here again." : "It is used once and not saved, because this server has no key to encrypt it."} />}
      <Input label="Parameter for the page" name="pageBy" maxLength={40} placeholder="page" hint="Only if the list comes in pages: DataForge asks for page 1, 2, 3 and so on, up to 20. “Link” headers work by themselves." />
      <Input label="Name" name="name" required maxLength={80} />
      <Send isBusy={isBusy} />
    </form>
  );
}

function Database({ isBusy, onSend }: Props) {
  const about = useSecrets();
  const [login, setLogin] = useState<Record<string, unknown> | null>(null);
  const [table, setTable] = useState("");
  const look = useMutation({ mutationFn: (body: Record<string, unknown>) => call<string[]>("POST", "/sources/database/tables", body), onSuccess: (tables, body) => { setLogin(body); setTable(tables[0] ?? ""); } });
  if (login && look.data) return (
    <form onSubmit={(event) => { event.preventDefault(); onSend("database", { name: new FormData(event.currentTarget).get("name"), login, table }); }}>
      {look.data.length === 0 ? <p>This user can’t read any table there.</p> : <><Select label="Table" value={table} options={look.data.map((one) => [one, one])} onPick={setTable} /><Input key={table} label="Name" name="name" required maxLength={80} defaultValue={nameOf(table.split(".").at(-1) ?? "")} /></>}
      <p className="row"><Send isBusy={isBusy} disabled={!table} /><button type="button" className="plain" onClick={() => setLogin(null)}>Other database</button></p>
    </form>
  );
  return (
    <form onSubmit={(event) => { event.preventDefault(); const all = Object.fromEntries(new FormData(event.currentTarget)); look.mutate({ ...all, port: Number(all.port) }); }}>
      <div className="two"><Input label="Server" name="host" required maxLength={253} placeholder="db.example.com" /><Input label="Port" name="port" type="number" min={1} max={65535} defaultValue={5432} required /></div>
      <Input label="Database" name="database" required maxLength={63} />
      <div className="two"><Input label="User" name="username" required maxLength={63} autoComplete="off" /><Input label="Password" name="password" type="password" autoComplete="off" maxLength={500} /></div>
      <p className="quiet">DataForge opens a read-only connection. Best is a user that can only read. {about && (about.keepsSecrets ? "The password is saved encrypted." : "The password is used once and not saved, so this dataset can’t be loaded again by itself.")}</p>
      <Wrong problem={look.error} />
      <button type="submit" disabled={look.isPending}>{look.isPending ? "Connecting…" : "Show the tables"}</button>
    </form>
  );
}

function Join({ isBusy, onSend }: Props) {
  const list = useQuery({ queryKey: ["datasets"], queryFn: () => call<Item[]>("GET", "/datasets") });
  const ready = list.data?.filter(({ loadedAt }) => loadedAt).sort((a, b) => a.madeFrom.length - b.madeFrom.length) ?? [];
  const [left, setLeft] = useState(""), [right, setRight] = useState(""), [leftKey, setLeftKey] = useState(""), [rightKey, setRightKey] = useState(""), [keepAll, setKeepAll] = useState(true);
  const leftId = left || ready[0]?.id, rightId = right || ready.find(({ id }) => id !== leftId)?.id;
  const one = useQuery({ queryKey: ["dataset", leftId], queryFn: () => call<Detail>("GET", `/datasets/${leftId}`), enabled: Boolean(leftId) }).data?.fields;
  const two = useQuery({ queryKey: ["dataset", rightId], queryFn: () => call<Detail>("GET", `/datasets/${rightId}`), enabled: Boolean(rightId) }).data?.fields;
  // The same name in both is a good guess.
  const guess = one?.find((field) => two?.some((other) => other.label.toLowerCase() === field.label.toLowerCase()))?.label;
  const a = one?.some(({ label }) => label === leftKey) ? leftKey : guess ?? one?.[0]?.label ?? "", b = two?.some(({ label }) => label === rightKey) ? rightKey : two?.find(({ label }) => label.toLowerCase() === guess?.toLowerCase())?.label ?? two?.[0]?.label ?? "";
  const nameLeft = ready.find(({ id }) => id === leftId)?.name, nameRight = ready.find(({ id }) => id === rightId)?.name;
  if (list.data && ready.length < 2) return <p>You need two datasets with a finished table. You have {ready.length}.</p>;
  return (
    <form onSubmit={(event) => { event.preventDefault(); onSend("join", { name: new FormData(event.currentTarget).get("name"), left: leftId, right: rightId, leftKey: a, rightKey: b, keepAll }); }}>
      <div className="two"><Select label="Take" value={leftId ?? ""} options={ready.map(({ id, name }) => [id, name])} onPick={setLeft} /><Select label="Its column" value={a} options={one?.map(({ label }) => [label, label]) ?? []} onPick={setLeftKey} /></div>
      <div className="two"><Select label="Add from" value={rightId ?? ""} options={ready.filter(({ id }) => id !== leftId).map(({ id, name }) => [id, name])} onPick={setRight} /><Select label="Where this column is the same" value={b} options={two?.map(({ label }) => [label, label]) ?? []} onPick={setRightKey} /></div>
      <label className="tick"><input type="checkbox" checked={keepAll} onChange={(event) => setKeepAll(event.target.checked)} />Keep all rows of {nameLeft}, also without a partner</label>
      <Input label="Name" name="name" required maxLength={80} key={`${leftId} ${rightId}`} defaultValue={nameLeft && nameRight ? `${nameLeft} and ${nameRight}`.slice(0, 80) : ""} />
      <p className="quiet">When one of the two gets new data, this dataset is made again.</p>
      <Send isBusy={isBusy} disabled={!a || !b || leftId === rightId} />
    </form>
  );
}

function Samples({ isBusy, onSend }: Props) {
  const about = useSecrets();
  return <ul className="samples">{about?.samples.map(({ key, name, file, about: text }) => <li key={key}><div><strong>{name}</strong><p>{text}</p><small>{file}</small></div><button type="button" className="plain" disabled={isBusy} aria-label={`Use ${name}`} onClick={() => onSend("sample", { key })}>Use</button></li>)}</ul>;
}
