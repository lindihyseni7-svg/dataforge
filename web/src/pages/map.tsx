import { Globe } from "lucide-react";
import { useLayoutEffect, useRef, useState } from "react";
import { Link } from "react-router";
import type { Item } from "../api";
import { sourceIcons } from "../canvas";
import { Empty, Loading, useTitle, Wrong } from "../ui";
import { count, formatName, sources } from "../words";
import { start, useDatasets } from "./desk";

/** How many steps a dataset is away from its first source. */
function depthOf(item: Item, all: Map<string, Item>): number {
  return item.madeFrom.length === 0 ? 0 : 1 + Math.max(0, ...item.madeFrom.map((id) => all.get(id)).filter((one) => one !== undefined).map((one) => depthOf(one, all)));
}

export function reach(id: string, all: Item[]): Set<string> {
  const found = new Set<string>();
  const walk = (from: string) => all.filter(({ madeFrom }) => madeFrom.includes(from)).forEach((next) => { if (!found.has(next.id)) { found.add(next.id); walk(next.id); } });
  walk(id);
  return found;
}

export function MapPage() {
  useTitle("Map");
  const list = useDatasets();
  if (list.isPending) return <Loading />;
  if (!list.data) return <Wrong problem={list.error} />;
  return <><div className="head"><div><h1>Map</h1><p>Where the data comes from, and what is made of it. Choose a dataset to see what depends on it.</p></div></div>
    {list.data.length === 0 ? <Empty title="There is nothing to draw yet"><p><Link to="/desk/new">Add data</Link>, and it appears here.</p></Empty> : <Drawing items={list.data} />}</>;
}

type Line = { from: string; to: string; path: string };

function Drawing({ items }: { items: Item[] }) {
  const [chosen, setChosen] = useState<string | null>(null);
  const [lines, setLines] = useState<Line[]>([]);
  const area = useRef<HTMLDivElement>(null);
  const all = new Map(items.map((item) => [item.id, item]));
  const depths = new Map(items.map((item) => [item.id, depthOf(item, all)]));
  const most = Math.max(...depths.values());
  const ordered = [...items].sort((a, b) => Number(items.some(({ madeFrom }) => madeFrom.includes(b.id))) - Number(items.some(({ madeFrom }) => madeFrom.includes(a.id))) || a.name.localeCompare(b.name));
  const shared = items.filter(({ isShared }) => isShared);
  const next = chosen ? reach(chosen, items) : new Set<string>();
  const pairs = [...items.map(({ id }) => [`s ${id}`, id] as const).filter(([, id]) => all.get(id)!.kind !== "JOIN"), ...items.flatMap(({ id, madeFrom }) => madeFrom.map((from) => [from, id] as const)), ...shared.map(({ id }) => [id, `p ${id}`] as const)];
  const key = JSON.stringify(pairs);

  useLayoutEffect(() => {
    const draw = () => {
      const box = area.current!.getBoundingClientRect();
      const at = (id: string) => area.current!.querySelector(`[data-id="${id}"]`)?.getBoundingClientRect();
      const isWide = box.width > 760;
      setLines((JSON.parse(key) as [string, string][]).flatMap(([from, to]) => {
        const a = at(from), b = at(to);
        if (!a || !b) return [];
        const x1 = (isWide ? a.right : a.left + 24) - box.left, y1 = (isWide ? a.top + a.height / 2 : a.bottom) - box.top, x2 = (isWide ? b.left : b.left + 24) - box.left, y2 = (isWide ? b.top + b.height / 2 : b.top) - box.top;
        return [{ from, to, path: isWide ? `M${x1} ${y1} C${x1 + (x2 - x1) / 2} ${y1} ${x1 + (x2 - x1) / 2} ${y2} ${x2} ${y2}` : `M${x1} ${y1} C${x1} ${y1 + (y2 - y1) / 2} ${x2} ${y1 + (y2 - y1) / 2} ${x2} ${y2}` }];
      }));
    };
    const watch = new ResizeObserver(draw);
    watch.observe(area.current!);
    draw();
    return () => watch.disconnect();
  }, [key]);

  const isLit = (from: string, to: string) => chosen !== null && (from === chosen || next.has(from) || to === chosen);
  const names = [...next].map((id) => all.get(id)!.name);
  const publics = shared.filter(({ id }) => id === chosen || next.has(id));
  return (
    <>
      <p className="map-say" role="status">{chosen === null ? `${count(items.length, "dataset")}. Nothing is chosen.` : <><b>{all.get(chosen)?.name}</b>{names.length === 0 && publics.length === 0 ? " is used by nothing else. A change here stays here." : <> is used by {names.length > 0 && names.join(", ")}{names.length > 0 && publics.length > 0 && " and "}{publics.length > 0 && count(publics.length, "public page")}.</>} {all.get(chosen) && <Link to={start(all.get(chosen)!)}>Open it</Link>}</>}</p>
      <div ref={area} className="map" style={{ "--columns": most + (shared.length > 0 ? 3 : 2) } as React.CSSProperties}>
        <svg aria-hidden="true" width="100%" height="100%">{lines.map(({ from, to, path }) => <path key={`${from} ${to}`} d={path} className={isLit(from, to) ? "lit" : chosen ? "dim" : undefined} />)}</svg>
        <div className="map-column"><h2>Sources</h2>{ordered.filter(({ kind }) => kind !== "JOIN").map(({ id, kind, format }) => { const Icon = sourceIcons[kind]; return <div key={id} data-id={`s ${id}`} className="map-source"><Icon aria-hidden="true" size={18} /><span>{sources[kind]}<small>{formatName(format)}</small></span></div>; })}</div>
        {Array.from({ length: most + 1 }, (_, depth) => <div key={depth} className="map-column"><h2>{depth === 0 ? "Datasets" : "Made from them"}</h2>{ordered.filter(({ id }) => depths.get(id) === depth).map(({ id, name, rows, scoreAfter }) => (
          <button key={id} type="button" data-id={id} aria-pressed={chosen === id} className={next.has(id) ? "next-one" : undefined} onClick={() => setChosen(chosen === id ? null : id)}><strong>{name}</strong><span>{count(rows, "row")}{scoreAfter !== null && `, quality ${scoreAfter}`}</span></button>
        ))}</div>)}
        {shared.length > 0 && <div className="map-column"><h2>Public</h2>{shared.map(({ id }) => <div key={id} data-id={`p ${id}`} className="map-source"><Globe aria-hidden="true" size={18} /><span>Public page<small>{all.get(id)!.name}</small></span></div>)}</div>}
      </div>
    </>
  );
}
