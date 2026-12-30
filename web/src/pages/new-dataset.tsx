import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { Link, useNavigate } from "react-router";
import { call } from "../api";
import { Input, useTitle, Wrong } from "../ui";

export function NewDataset() {
  useTitle("Add a file");
  const [file, setFile] = useState<File | null>(null);
  const [isOver, setIsOver] = useState(false);
  const [name, setName] = useState("");
  const [address, setAddress] = useState("");
  const navigate = useNavigate();
  const client = useQueryClient();
  const send = useMutation({
    mutationFn: () => {
      if (!file) return call<{ id: string }>("POST", "/datasets/address", { name, address });
      const form = new FormData();
      form.set("name", name);
      form.set("file", file);
      return call<{ id: string }>("POST", "/datasets/file", form);
    },
    onSuccess: ({ id }) => { void client.invalidateQueries({ queryKey: ["datasets"] }); void navigate(`/desk/${id}/recipe`); },
  });
  const take = (chosen: File | undefined) => { if (!chosen) return; setFile(chosen); setAddress(""); if (!name) setName(chosen.name.replace(/\.\w+$/, "").replace(/[-_]+/g, " ").slice(0, 80)); };
  return (
    <form className="new" onSubmit={(event) => { event.preventDefault(); send.mutate(); }}>
      <p><Link to="/desk">Datasets</Link></p>
      <h1>Add a file</h1>
      <label className={isOver ? "drop over" : "drop"} onDragOver={(event) => { event.preventDefault(); setIsOver(true); }} onDragLeave={() => setIsOver(false)} onDrop={(event) => { event.preventDefault(); setIsOver(false); take(event.dataTransfer.files[0]); }}>
        <strong>{file ? file.name : "Drop a CSV file here"}</strong>
        <span>{file ? "Click to choose another one" : "or click to choose one, up to 5 MB and 100,000 rows"}</span>
        <input type="file" accept=".csv,.tsv,.txt,text/csv" onChange={(event) => take(event.target.files?.[0])} />
      </label>
      <Input label="Or the address of a CSV file" type="url" placeholder="https://" value={address} maxLength={2000} hint="DataForge can load it again every day." onChange={(event) => { setAddress(event.target.value); if (event.target.value) setFile(null); }} />
      <Input label="Name" value={name} required maxLength={80} onChange={(event) => setName(event.target.value)} />
      <Wrong problem={send.error} />
      <button type="submit" disabled={send.isPending || (!file && !address)}>{send.isPending ? "Reading the file…" : "Read the file"}</button>
    </form>
  );
}
