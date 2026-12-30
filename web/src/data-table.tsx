import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { useEffect, useState } from "react";
import { call, type Cell, type Chart, type ChartData, type Field } from "./api";
import { ChartForm, chartName, ChartView, firstChart } from "./chart";
import { Loading, Wrong } from "./ui";
import { cell, count } from "./words";

type Filter = { key: string; value: string };

function useSlow(value: string) {
  const [slow, setSlow] = useState(value);
  useEffect(() => { const timer = setTimeout(() => setSlow(value), 250); return () => clearTimeout(timer); }, [value]);
  return slow;
}

/** The chart and the rows belong together: a click on a bar shows its rows. Used by the owner and by the public page. */
export function DataView({ path, version, fields, chart: saved, onKeepChart }: { path: string; version: string | null; fields: Field[]; chart: Chart | null; onKeepChart?: (chart: Chart) => void }) {
  const [chart, setChart] = useState(saved ?? firstChart(fields));
  const [filter, setFilter] = useState<Filter | null>(null);
  const [search, setSearch] = useState("");
  const [sort, setSort] = useState<{ key: string; down: boolean } | null>(null);
  const [page, setPage] = useState(0);
  const words = useSlow(search);

  const chartQuery = new URLSearchParams({ by: chart.by, measure: chart.measure, ...(chart.of && { of: chart.of }) }).toString();
  const drawn = useQuery({ queryKey: [path, "chart", version, chartQuery], queryFn: () => call<ChartData>("GET", `${path}/chart?${chartQuery}`), placeholderData: keepPreviousData });
  const what = new URLSearchParams({ ...(words && { search: words }), ...(sort && { sort: sort.key, down: String(sort.down) }), ...(filter && { filter: filter.key, value: filter.value }) }).toString();
  const rows = useQuery({ queryKey: [path, "rows", version, what, page], queryFn: () => call<{ rows: Cell[][]; total: number }>("GET", `${path}/rows?${what}&page=${page}`), placeholderData: keepPreviousData });
  const isKept = saved !== null && saved.by === chart.by && saved.measure === chart.measure && saved.of === chart.of;
  const pages = Math.max(1, Math.ceil((rows.data?.total ?? 0) / 50));
  const filterField = fields.find(({ key }) => key === filter?.key);

  return (
    <>
      <section aria-labelledby="chart-name" className="chart-part">
        <div className="chart-side">
          <h2 id="chart-name">{chartName(chart, fields)}</h2>
          <ChartForm chart={chart} fields={fields} onChange={setChart} />
          {onKeepChart && <button type="button" className="plain" disabled={isKept} onClick={() => onKeepChart(chart)}>{isKept ? "Shown first" : "Show this chart first"}</button>}
        </div>
        <div className="chart-main"><Wrong problem={drawn.error} />{drawn.isPending ? <Loading /> : drawn.data && <ChartView key={chartQuery} data={drawn.data} name={chartName(chart, fields)} onPick={(value) => { setFilter({ key: chart.by, value }); setPage(0); }} />}</div>
      </section>

      <section aria-labelledby="rows-name">
        <div className="rows-head">
          <h2 id="rows-name">{rows.data ? count(rows.data.total, "row") : "Rows"}</h2>
          <input type="search" aria-label="Search the rows" placeholder="Search the rows" value={search} onChange={(event) => { setSearch(event.target.value); setPage(0); }} />
          {filter && filterField && <button type="button" className="marker" onClick={() => { setFilter(null); setPage(0); }} aria-label={`Show all rows again, not only ${filterField.label}: ${filter.value || "empty"}`}>{filterField.label}: {filterField.type === "YES_NO" ? cell(filter.value === "true", "YES_NO") : filter.value || "empty"} ×</button>}
          <a className="plain" href={`/api${path}/export?${what}`} download>Download as CSV</a>
        </div>
        <Wrong problem={rows.error} />
        {rows.isPending ? <Loading /> : rows.data && (
          <div className="scroll" tabIndex={0} role="region" aria-labelledby="rows-name">
            <table className="data">
              <thead><tr>{fields.map(({ key, label, type }) => {
                const isSorted = sort?.key === key;
                return <th key={key} scope="col" className={type === "NUMBER" ? "is-number" : undefined} aria-sort={isSorted ? (sort.down ? "descending" : "ascending") : undefined}>
                  <button type="button" onClick={() => { setSort(!isSorted ? { key, down: type !== "TEXT" } : sort.down === (type !== "TEXT") ? { key, down: !sort.down } : null); setPage(0); }}>{label}<span aria-hidden="true">{isSorted ? (sort.down ? " ↓" : " ↑") : ""}</span></button></th>;
              })}</tr></thead>
              <tbody>{rows.data.rows.map((row, index) => <tr key={index}>{fields.map(({ key, type }, place) => <td key={key} className={type === "NUMBER" ? "is-number" : type === "TEXT" ? undefined : "is-exact"}>{cell(row[place] ?? null, type)}</td>)}</tr>)}</tbody>
            </table>
            {rows.data.total === 0 && <p className="quiet">No row fits. Try another word.</p>}
          </div>
        )}
        {pages > 1 && <p className="pager"><button type="button" className="plain" disabled={page === 0} onClick={() => setPage(page - 1)}>Back</button><span>Page {page + 1} of {pages}</span><button type="button" className="plain" disabled={page + 1 >= pages} onClick={() => setPage(page + 1)}>Next</button></p>}
      </section>
    </>
  );
}
