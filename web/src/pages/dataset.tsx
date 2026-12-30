import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect, useRef } from "react";
import { Link, NavLink, useParams } from "react-router";
import { call, isActive, Problem, type Chart, type Detail, type Run } from "../api";
import { DataView } from "../data-table";
import { Loading, useTitle, Wrong } from "../ui";
import { count, when } from "../words";
import { Missing } from "./missing";
import { RecipeEditor } from "./recipe";
import { RunList } from "./runs";
import { DatasetSettings } from "./dataset-settings";

export function DatasetPage() {
  const { id, part = "table" } = useParams();
  const path = `/datasets/${id}`;
  const client = useQueryClient();
  const detail = useQuery({ queryKey: ["dataset", id], queryFn: () => call<Detail>("GET", path) });
  const runs = useQuery({ queryKey: ["runs", id], queryFn: () => call<Run[]>("GET", `${path}/runs`), refetchInterval: (query) => query.state.data?.some(({ status }) => isActive(status)) ? 700 : false });
  const last = runs.data?.[0];
  const active = last !== undefined && isActive(last.status);
  const wasActive = useRef(false);
  // When a run ends, there is a new table.
  useEffect(() => {
    if (wasActive.current && !active) { void client.invalidateQueries({ queryKey: ["dataset", id] }); void client.invalidateQueries({ queryKey: ["datasets"] }); }
    wasActive.current = active;
  }, [active, client, id]);
  const refresh = () => Promise.all([client.invalidateQueries({ queryKey: ["runs", id] }), client.invalidateQueries({ queryKey: ["dataset", id] })]);
  const again = useMutation({ mutationFn: () => call("POST", `${path}/runs`), onSuccess: refresh });
  const keep = useMutation({ mutationFn: (chart: Chart) => call("PUT", `${path}/chart`, chart), onSuccess: refresh });
  useTitle(detail.data?.name ?? "Dataset");

  if (detail.error instanceof Problem && (detail.error.status === 404 || detail.error.status === 400)) return <Missing />;
  if (detail.isPending || runs.isPending) return <Loading />;
  if (!detail.data) return <Wrong problem={detail.error} />;
  const { name, sourceUrl, fields, loadedAt, rows, recipe, chart } = detail.data;
  return (
    <>
      <p className="crumb"><Link to="/desk">Datasets</Link></p>
      <div className="head">
        <div><h1>{name}</h1><p role="status">{active ? "Working on it…" : loadedAt ? `${count(rows, "row")}, loaded ${when(loadedAt)}` : "Nothing is loaded yet. Check the recipe, then run it."}</p></div>
        {sourceUrl && loadedAt && <button type="button" className="plain" disabled={active || again.isPending} onClick={() => again.mutate()}>Load again</button>}
      </div>
      {last?.status === "FAILED" && <p role="alert" className="wrong">The last run failed. {last.problem} {loadedAt && "You still see the table from before."}</p>}
      <Wrong problem={again.error ?? keep.error} />
      <nav className="tabs" aria-label="Parts of the dataset"><NavLink to={`/desk/${id}`} end>Table</NavLink><NavLink to={`/desk/${id}/recipe`}>Recipe</NavLink><NavLink to={`/desk/${id}/runs`}>Runs</NavLink><NavLink to={`/desk/${id}/settings`}>Share and settings</NavLink></nav>
      {part === "table" ? fields ? <DataView key={JSON.stringify(fields)} path={path} version={loadedAt} fields={fields} chart={chart} onKeepChart={(chosen) => keep.mutate(chosen)} /> : <p className="quiet">{active ? "The table is on its way." : <>There is no table yet. <Link to={`/desk/${id}/recipe`}>Open the recipe</Link></>}</p>
        : part === "recipe" ? <RecipeEditor key={id} id={id!} saved={recipe} isFirst={!loadedAt} onRun={refresh} />
        : part === "runs" ? <RunList id={id!} runs={runs.data ?? []} columns={recipe.columns} />
        : part === "settings" ? <DatasetSettings key={id} dataset={detail.data} onSaved={refresh} /> : <Missing />}
    </>
  );
}
