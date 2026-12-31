import { useQuery } from "@tanstack/react-query";
import { Globe, Search, UserRound } from "lucide-react";
import { useState } from "react";
import { Link } from "react-router";
import { call, isActive, type Item } from "../api";
import { sourceIcons } from "../canvas";
import { Empty, Loading, Temper, useTitle, Wrong } from "../ui";
import { count, every, formatName, sources, when } from "../words";

export const useDatasets = () => useQuery({ queryKey: ["datasets"], queryFn: () => call<Item[]>("GET", "/datasets"), refetchInterval: (query) => query.state.data?.some(({ status }) => isActive(status)) ? 1_000 : 60_000 });
export const start = ({ id, status, loadedAt }: Item) => status === "NEW" || !loadedAt ? `/desk/${id}/check` : `/desk/${id}`;

export function Desk() {
  useTitle("Catalog");
  const list = useDatasets();
  const [words, setWords] = useState("");
  const [tag, setTag] = useState<string | null>(null);
  const all = list.data ?? [];
  const tags = [...new Set(all.flatMap((item) => item.tags))].sort();
  const wish = words.trim().toLowerCase();
  const found = all.filter((item) => (!tag || item.tags.includes(tag)) && (!wish || [item.name, item.description, ...item.tags, ...item.columnNames].some((text) => text.toLowerCase().includes(wish))));
  return (
    <>
      <div className="head"><div><h1>Catalog</h1>{all.length > 0 && <p>{count(all.length, "dataset")}, {count(all.reduce((sum, { rows }) => sum + rows, 0), "row")} in all tables</p>}</div>
        {all.length > 1 && <label className="search"><Search aria-hidden="true" size={18} /><input type="search" aria-label="Search names, columns and tags" placeholder="Name, column or tag" value={words} onChange={(event) => setWords(event.target.value)} /></label>}</div>
      {tags.length > 0 && <div className="tags" role="group" aria-label="Tags">{tags.map((one) => <button key={one} type="button" aria-pressed={tag === one} onClick={() => setTag(tag === one ? null : one)}>{one}</button>)}</div>}
      <Wrong problem={list.error} />
      {list.isPending ? <Loading /> : all.length === 0
        ? <Empty title="Nothing is here yet"><p>Bring a file, paste cells from Excel, or connect an API or a database. DataForge looks at it and suggests what to repair.</p><p className="row"><Link to="/desk/new" className="button">Add data</Link><Link to="/desk/new?from=SAMPLE" className="plain">Try an example</Link></p></Empty>
        : found.length === 0 ? <p className="quiet">No dataset fits. Try another word.</p>
        : <ul className="ledger">{found.map((item) => <Row key={item.id} item={item} wish={wish} />)}</ul>}
    </>
  );
}

function Row({ item, wish }: { item: Item; wish: string }) {
  const { name, kind, format, everyHours, rows, columns, loadedAt, status, problem, scoreBefore, scoreAfter, description, tags, columnNames, personal, isShared } = item;
  const Icon = sourceIcons[kind];
  const hits = wish ? columnNames.filter((column) => column.toLowerCase().includes(wish)) : [];
  return (
    <li>
      <Icon aria-hidden="true" size={22} className="ledger-icon" />
      <div className="ledger-what"><h2><Link to={start(item)}>{name}</Link></h2>{description && <p>{description}</p>}
        <p className="meta"><span>{sources[kind]}{kind !== "JOIN" && `, ${formatName(format)}`}</span>{everyHours && <span>Loaded {every(everyHours)}</span>}{hits.length > 0 && <span>Has {hits.slice(0, 3).join(", ")}</span>}{tags.map((tag) => <span key={tag}>#{tag}</span>)}
          {personal > 0 && <span className="flag"><UserRound aria-hidden="true" size={14} />{count(personal, "readable column")} about people</span>}{isShared && <span className="flag"><Globe aria-hidden="true" size={14} />Public</span>}</p></div>
      <div className="ledger-size">{isActive(status) ? <strong>Working…</strong> : loadedAt ? <><strong>{count(rows, "row")}</strong><span>{count(columns, "column")}</span></> : <strong>{status === "NEW" ? "Not run yet" : "No data yet"}</strong>}
        <small className={status === "FAILED" ? "bad" : undefined}>{status === "FAILED" ? `Last run failed: ${problem ?? ""}` : loadedAt ? when(loadedAt) : ""}</small></div>
      <Temper before={scoreBefore} after={scoreAfter} />
    </li>
  );
}
