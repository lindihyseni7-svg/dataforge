import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { RefreshCw } from "lucide-react";
import { useEffect, useRef } from "react";
import { Link, NavLink, useParams } from "react-router";
import { call, isActive, Problem, type Chart, type Detail, type Run } from "../api";
import { DataView } from "../data-table";
import { Empty, Loading, Temper, useTitle, Wrong } from "../ui";
import { count, when } from "../words";
import { Check } from "./check";
import { ColumnsPage } from "./columns";
import { DatasetSettings } from "./dataset-settings";
import { MatchColumns } from "./match-columns";
import { Missing } from "./missing";
import { Pipeline } from "./pipeline";
import { RunList } from "./runs";

export function DatasetPage() {
  const { id, part = "table" } = useParams();
  const path = `/datasets/${id}`;
  const client = useQueryClient();
  const detail = useQuery({ queryKey: ["dataset", id], queryFn: () => call<Detail>("GET", path) });
  const runs = useQuery({ queryKey: ["runs", id], queryFn: () => call<Run[]>("GET", `${path}/runs`), refetchInterval: (query) => query.state.data?.some(({ status }) => isActive(status)) ? 700 : false });
  const last = runs.data?.[0];
  const active = last !== undefined && isActive(last.status);
  const good = runs.data?.find(({ status }) => status === "DONE");
  const wasActive = useRef(false);
  // When a run ends, there is a new table.
  useEffect(() => {
    if (wasActive.current && !active) { void client.invalidateQueries({ queryKey: ["dataset", id] }); void client.invalidateQueries({ queryKey: ["datasets"] }); }
    wasActive.current = active;
  }, [active, client, id]);
  // On a phone the row of parts is wider than the screen.
  const isReady = Boolean(detail.data);
  useEffect(() => { const active = document.querySelector<HTMLElement>(".tabs .active"); if (active) active.parentElement!.scrollLeft = active.offsetLeft - 40; }, [part, isReady]);
  const refresh = () => Promise.all([client.invalidateQueries({ queryKey: ["runs", id] }), client.invalidateQueries({ queryKey: ["dataset", id] }), client.invalidateQueries({ queryKey: ["datasets"] })]);
  const again = useMutation({ mutationFn: () => call("POST", `${path}/runs`), onSuccess: refresh });
  const keep = useMutation({ mutationFn: (chart: Chart) => call("PUT", `${path}/chart`, chart), onSuccess: refresh });
  useTitle(detail.data?.name ?? "Dataset");

  if (detail.error instanceof Problem && (detail.error.status === 404 || detail.error.status === 400)) return <Missing />;
  if (detail.isPending || runs.isPending) return <Loading rows={6} />;
  if (!detail.data) return <Wrong problem={detail.error} />;
  const { name, description, canLoadAgain, fields, loadedAt, rows, chart, madeFrom, usedBy } = detail.data;
  return (
    <>
      <div className="head">
        <div><p className="crumb"><Link to="/desk">Catalog</Link></p><h1>{name}</h1>{description && <p className="about">{description}</p>}
          <p role="status">{active ? "Working on it…" : loadedAt ? `${count(rows, "row")}, loaded ${when(loadedAt)}` : "Not run yet. Check the file, then make the table."}</p>
          {(madeFrom.length > 0 || usedBy.length > 0) && <p className="links">{madeFrom.length > 0 && <span>Made from {madeFrom.map((link, index) => <span key={link.id}>{index > 0 && " and "}<Link to={`/desk/${link.id}`}>{link.name}</Link></span>)}</span>}{usedBy.length > 0 && <span>Used by {usedBy.map((link, index) => <span key={link.id}>{index > 0 && ", "}<Link to={`/desk/${link.id}`}>{link.name}</Link></span>)}</span>}</p>}</div>
        <div className="head-end">{good && <Temper before={good.scoreBefore} after={good.scoreAfter} size="big" />}
          {canLoadAgain && loadedAt && <button type="button" className="plain" disabled={active || again.isPending} onClick={() => again.mutate()}><RefreshCw aria-hidden="true" size={16} />Load again</button>}</div>
      </div>
      {last?.status === "FAILED" && <div role="alert" className="wrong"><span>The last run failed. {last.problem} {loadedAt && "You still see the table from before."}</span></div>}
      {last?.status === "FAILED" && last.problem?.includes("has no column") && <MatchColumns dataset={detail.data} onSaved={refresh} />}
      <Wrong problem={again.error ?? keep.error} />
      <nav className="tabs" aria-label="Parts of the dataset"><NavLink to={`/desk/${id}/check`}>Check</NavLink><NavLink to={`/desk/${id}/pipeline`}>Pipeline</NavLink><NavLink to={`/desk/${id}`} end>Table</NavLink><NavLink to={`/desk/${id}/columns`}>Columns</NavLink><NavLink to={`/desk/${id}/runs`}>Runs</NavLink><NavLink to={`/desk/${id}/settings`}>Share and settings</NavLink></nav>
      {part === "table" ? fields ? <DataView key={JSON.stringify(fields)} path={path} version={loadedAt} fields={fields} chart={chart} onKeepChart={(chosen) => keep.mutate(chosen)} />
          : active ? <Loading /> : <Empty title="There is no table yet"><p>First look at what DataForge found in the file.</p><p className="row"><Link to={`/desk/${id}/check`} className="button">Check the file</Link></p></Empty>
        : part === "check" ? <Check dataset={detail.data} onSaved={refresh} />
        : part === "pipeline" ? <Pipeline key={`${id} ${detail.data.file.fetchedAt}`} dataset={detail.data} onRun={refresh} />
        : part === "columns" ? <ColumnsPage key={id} dataset={detail.data} onSaved={refresh} />
        : part === "runs" ? <RunList id={id!} runs={runs.data ?? []} columns={detail.data.recipe.columns} />
        : part === "settings" ? <DatasetSettings key={id} dataset={detail.data} onSaved={refresh} /> : <Missing />}
    </>
  );
}
