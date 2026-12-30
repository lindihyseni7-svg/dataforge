import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";
import { call, isActive, type Item } from "../api";
import { Loading, useTitle, Wrong } from "../ui";
import { count, when } from "../words";

export function Desk() {
  useTitle("Datasets");
  const list = useQuery({ queryKey: ["datasets"], queryFn: () => call<Item[]>("GET", "/datasets"), refetchInterval: (query) => query.state.data?.some(({ status }) => isActive(status)) ? 1_000 : 60_000 });
  return (
    <>
      <div className="head"><h1>Datasets</h1><Link to="/desk/new" className="button">Add a file</Link></div>
      <Wrong problem={list.error} />
      {list.isPending ? <Loading /> : list.data?.length === 0
        ? <p className="quiet">You have no datasets yet. Add a CSV file, and DataForge suggests how to clean it.</p>
        : <ul className="ledger">{list.data?.map(({ id, name, fromAddress, everyHours, rows, columns, loadedAt, status, problem }) => (
          <li key={id}>
            <div><h2><Link to={status === "NEW" ? `/desk/${id}/recipe` : `/desk/${id}`}>{name}</Link></h2><p>{fromAddress ? "From an address" : "From a file"}{everyHours && `, loaded every ${everyHours === 24 ? "day" : everyHours === 168 ? "week" : `${everyHours} hours`}`}</p></div>
            <p>{isActive(status) ? <strong>Working…</strong> : status === "NEW" ? <strong>Check the recipe</strong> : loadedAt ? <><strong>{count(rows, "row")}</strong>, {count(columns, "column")}</> : <strong>No data yet</strong>}
              <small className={status === "FAILED" ? "bad" : undefined}>{status === "FAILED" ? `Last run failed: ${problem ?? ""}` : loadedAt ? `Loaded ${when(loadedAt)}` : ""}</small></p>
          </li>
        ))}</ul>}
    </>
  );
}
