import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { useNavigate } from "react-router";
import { call, type Detail } from "../api";
import { Ask, Input, Select, Wrong } from "../ui";
import { schedules, when } from "../words";

export function DatasetSettings({ dataset, onSaved }: { dataset: Detail; onSaved: () => Promise<unknown> }) {
  const [name, setName] = useState(dataset.name);
  const [everyHours, setEveryHours] = useState(dataset.everyHours);
  const [asks, setAsks] = useState(false);
  const navigate = useNavigate();
  const client = useQueryClient();
  const path = `/datasets/${dataset.id}`;
  const save = useMutation({ mutationFn: () => call("PUT", path, { name, everyHours }), onSuccess: onSaved });
  const share = useMutation({ mutationFn: (isShared: boolean) => call("PUT", `${path}/share`, { isShared }), onSuccess: onSaved });
  const remove = useMutation({ mutationFn: () => call("DELETE", path), onSuccess: async () => { await navigate("/desk"); client.removeQueries({ queryKey: ["dataset", dataset.id] }); void client.invalidateQueries({ queryKey: ["datasets"] }); } });
  const link = `${location.origin}/p/${dataset.shareCode}`;
  return (
    <div className="settings">
      <section><h2>Public page</h2>
        {dataset.shareCode
          ? <><p>Everybody with this link can see and download the clean table. The rows that were set aside stay with you.</p><p><a href={link}>{link}</a></p><button type="button" className="plain" disabled={share.isPending} onClick={() => share.mutate(false)}>Stop sharing</button></>
          : <><p>Make a page with the chart and the clean table that everybody with the link can open.</p><button type="button" disabled={share.isPending || !dataset.fields} onClick={() => share.mutate(true)}>Make a public page</button>{!dataset.fields && <p className="quiet">First run the recipe.</p>}</>}
        <Wrong problem={share.error} />
      </section>
      <section><h2>Settings</h2>
        <form onSubmit={(event) => { event.preventDefault(); save.mutate(); }}>
          <Input label="Name" value={name} required maxLength={80} onChange={(event) => setName(event.target.value)} />
          {dataset.sourceUrl && <><Select label="Load the file again" value={String(everyHours)} options={schedules.map(([hours, text]) => [String(hours), text])} onPick={(value) => setEveryHours(value === "null" ? null : Number(value))} /><p className="quiet">{dataset.sourceUrl}{dataset.nextRunAt && <><br />Next time: {when(dataset.nextRunAt)}</>}</p></>}
          <Wrong problem={save.error} />
          <p className="row"><button type="submit" disabled={save.isPending}>Save</button><span role="status">{save.isSuccess && "Saved."}</span></p>
        </form>
      </section>
      <section><h2>Delete the dataset</h2><p>The file, the table and all runs are deleted.</p><button type="button" className="danger" onClick={() => setAsks(true)}>Delete dataset</button>
        <Ask open={asks} title={`Delete “${dataset.name}”?`} action="Delete it" isBusy={remove.isPending} onYes={() => remove.mutate()} onClose={() => setAsks(false)}><p>This can’t be undone.</p><Wrong problem={remove.error} /></Ask></section>
    </div>
  );
}
