import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useRef, useState } from "react";
import { useNavigate } from "react-router";
import { call, type Change, type Detail } from "../api";
import { Area, Ask, Input, Select, Wrong } from "../ui";
import { changeText, originText, schedules, when } from "../words";
import { EventList } from "./history";
import { Match } from "./match-columns";

type Replaced = { isUsed: boolean; changes: Change[]; missing: string[]; columns: string[] };

export function DatasetSettings({ dataset, onSaved }: { dataset: Detail; onSaved: () => Promise<unknown> }) {
  const [name, setName] = useState(dataset.name);
  const [everyHours, setEveryHours] = useState(dataset.everyHours);
  const [description, setDescription] = useState(dataset.description);
  const [tags, setTags] = useState(dataset.tags.join(", "));
  const [least, setLeast] = useState(dataset.leastScore?.toString() ?? "");
  const [asks, setAsks] = useState(false);
  const navigate = useNavigate();
  const client = useQueryClient();
  const path = `/datasets/${dataset.id}`;
  const save = useMutation({ mutationFn: () => call("PUT", path, { name, everyHours, description, tags: tags.split(",").map((tag) => tag.trim()).filter(Boolean), leastScore: least === "" ? null : Number(least) }), onSuccess: onSaved });
  const share = useMutation({ mutationFn: (isShared: boolean) => call("PUT", `${path}/share`, { isShared }), onSuccess: onSaved });
  const remove = useMutation({ mutationFn: () => call("DELETE", path), onSuccess: async () => { await navigate("/desk"); client.removeQueries({ queryKey: ["dataset", dataset.id] }); void client.invalidateQueries({ queryKey: ["datasets"] }); } });
  const open = dataset.recipe.columns.filter(({ name: column, keep }) => keep && dataset.known?.some((one) => one.name === column && one.personal) && !dataset.recipe.steps.some((step) => step.kind === "MASK" && step.column === column)).map(({ label }) => label);
  const link = `${location.origin}/p/${dataset.shareCode}`;
  return (
    <div className="settings">
      <section><h2>Public page</h2>
        {dataset.shareCode
          ? <><p>Everybody with this link can see and download the clean table. The rows that were set aside stay with you.</p><p><a href={link}>{link}</a></p><button type="button" className="plain" disabled={share.isPending} onClick={() => share.mutate(false)}>Stop sharing</button></>
          : <><p>Make a page with the chart and the clean table that everybody with the link can open.</p><button type="button" disabled={share.isPending || !dataset.fields} onClick={() => share.mutate(true)}>Make a public page</button>{!dataset.fields && <p className="quiet">First make the table.</p>}</>}
        {open.length > 0 && <p className="warn"><b>{open.join(", ")}</b> {open.length === 1 ? "is" : "are"} about people. {dataset.shareCode ? "Everybody with the link can read this." : "Everybody with the link could read this."} You can hide it in the pipeline.</p>}
        <Wrong problem={share.error} />
      </section>
      {!dataset.canLoadAgain && ["FILE", "PASTE", "SAMPLE"].includes(dataset.origin.kind) && dataset.loadedAt && <NewVersion dataset={dataset} onSaved={onSaved} />}
      <section><h2>Settings</h2>
        <form onSubmit={(event) => { event.preventDefault(); save.mutate(); }}>
          <Input label="Name" value={name} required maxLength={80} onChange={(event) => setName(event.target.value)} />
          <Area label="What it is" rows={3} maxLength={600} value={description} onChange={(event) => setDescription(event.target.value)} />
          <Input label="Tags" value={tags} hint="With commas between, at most 8" onChange={(event) => setTags(event.target.value)} />
          <Input label="Stop a run when the quality of the file is under" type="number" min={1} max={100} value={least} hint="From 1 to 100. Leave it empty for no limit. The last good table stays." onChange={(event) => setLeast(event.target.value)} />
          {dataset.canLoadAgain && <><Select label="Load it again" value={String(everyHours)} options={schedules.map(([hours, text]) => [String(hours), text])} onPick={(value) => setEveryHours(value === "null" ? null : Number(value))} /><p className="quiet">{originText(dataset.origin)}{dataset.nextRunAt && <><br />Next time: {when(dataset.nextRunAt)}</>}</p></>}
          <Wrong problem={save.error} />
          <p className="row"><button type="submit" disabled={save.isPending}>Save</button><span role="status">{save.isSuccess && "Saved."}</span></p>
        </form>
      </section>
      <section><h2>History</h2><EventList dataset={dataset.id} /></section>
      <section><h2>Delete the dataset</h2><p>The file, the table and all runs are deleted.</p><button type="button" className="danger" onClick={() => setAsks(true)}>Delete dataset</button>
        <Ask open={asks} title={`Delete “${dataset.name}”?`} action="Delete it" isBusy={remove.isPending} onYes={() => remove.mutate()} onClose={() => setAsks(false)}><p>This can’t be undone.{dataset.usedBy.length > 0 && ` ${dataset.usedBy.map((one) => one.name).join(", ")} can’t get new data after that.`}</p><Wrong problem={remove.error} /></Ask></section>
    </div>
  );
}

function NewVersion({ dataset, onSaved }: { dataset: Detail; onSaved: () => Promise<unknown> }) {
  const input = useRef<HTMLInputElement>(null);
  const [file, setFile] = useState<File | null>(null);
  const send = useMutation({
    mutationFn: ({ chosen, names }: { chosen: File; names?: Record<string, string | null> }) => { const form = new FormData(); form.set("file", chosen); if (names) form.set("names", JSON.stringify(names)); return call<Replaced>("POST", `/datasets/${dataset.id}/file`, form); },
    onSuccess: ({ isUsed }) => (isUsed ? onSaved() : undefined),
  });
  return (
    <section><h2>New version of the file</h2><p>It goes through the same pipeline. If its columns changed, you see it before anything happens.</p>
      <input ref={input} type="file" className="hidden" aria-label="New version of the file" tabIndex={-1} onChange={(event) => { const chosen = event.target.files?.[0]; if (chosen) { setFile(chosen); send.mutate({ chosen }); } event.target.value = ""; }} />
      <button type="button" className="plain" disabled={send.isPending} onClick={() => input.current!.click()}>{send.isPending ? "Reading…" : "Choose the new file"}</button>
      {send.data && <p role="status">{send.data.isUsed ? "The new file is used now. " : "The new file is not used yet. "}{send.data.changes.length === 0 ? "Its columns are the same." : `${send.data.changes.map(changeText).join(", ")}.`}</p>}
      {send.data && !send.data.isUsed && file && <Match missing={send.data.missing} columns={send.data.columns} changes={send.data.changes} isBusy={send.isPending} onSend={(names) => send.mutate({ chosen: file, names })} />}
      <Wrong problem={send.error} /></section>
  );
}
