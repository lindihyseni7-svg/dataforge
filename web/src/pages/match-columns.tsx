import { useMutation, useQuery } from "@tanstack/react-query";
import { useState } from "react";
import { call, type Change, type ChangeSet, type Detail } from "../api";
import { Select, Wrong } from "../ui";

/** The recipe needs columns that the file doesn't have any more. Only a person can say what became of them. */
export function Match({ missing, columns, changes, isBusy, onSend }: { missing: string[]; columns: string[]; changes: Change[]; isBusy: boolean; onSend: (names: Record<string, string | null>) => void }) {
  const [names, setNames] = useState<Record<string, string>>(() => Object.fromEntries(missing.map((name) => [name, changes.find(({ kind, column }) => kind === "RENAMED" && column === name)?.to ?? ""])));
  return (
    <form className="match" onSubmit={(event) => { event.preventDefault(); onSend(Object.fromEntries(missing.map((name) => [name, names[name] || null]))); }}>
      <h2>Which column is it now?</h2><p>The pipeline needs these columns, and the new data doesn’t have them.</p>
      {missing.map((name) => <Select key={name} label={name} value={names[name] ?? ""} options={[["", "It is gone. Leave it out"], ...columns.map((one) => [one, one] as const)]} onPick={(next) => setNames({ ...names, [name]: next })} />)}
      <button type="submit" disabled={isBusy}>Use these and run</button>
    </form>
  );
}

export function MatchColumns({ dataset, onSaved }: { dataset: Detail; onSaved: () => Promise<unknown> }) {
  const changes = useQuery({ queryKey: ["changes", dataset.id, dataset.file.fetchedAt], queryFn: () => call<ChangeSet[]>("GET", `/datasets/${dataset.id}/changes`), staleTime: 0 }).data?.[0]?.changes;
  const save = useMutation({ mutationFn: (names: Record<string, string | null>) => call("PUT", `/datasets/${dataset.id}/names`, { names }), onSuccess: onSaved });
  if (!changes) return null;
  const missing = changes.filter(({ kind, column }) => (kind === "REMOVED" || kind === "RENAMED") && dataset.recipe.columns.some(({ name, made }) => name === column && !made)).map(({ column }) => column);
  const added = changes.flatMap(({ kind, column, to }) => (kind === "ADDED" ? [column] : kind === "RENAMED" ? [to!] : []));
  return missing.length > 0 && <><Match missing={missing} columns={added} changes={changes} isBusy={save.isPending} onSend={(names) => save.mutate(names)} /><Wrong problem={save.error} /></>;
}
