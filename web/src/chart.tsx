import { useState } from "react";
import type { Chart, ChartData, Field, Measure } from "./api";
import { compact, count, measures, number, period } from "./words";
import { Select } from "./ui";

export const chartName = (chart: Chart, fields: Field[]) => {
  const label = (key: string | null) => fields.find((field) => field.key === key)?.label ?? "";
  return `${chart.measure === "COUNT" ? "Rows" : `${measures[chart.measure]} of ${label(chart.of)}`} by ${label(chart.by)}`;
};

/** The first chart: a sum over time when there is one, or else what the rows are about. */
export function firstChart(fields: Field[]): Chart {
  const time = fields.find(({ type }) => type === "DATE" || type === "TIME");
  const by = time ?? fields.find(({ type }) => type === "TEXT") ?? fields[0]!;
  return { by: by.key, measure: "COUNT", of: null };
}

export function ChartForm({ chart, fields, onChange }: { chart: Chart; fields: Field[]; onChange: (chart: Chart) => void }) {
  const withNumbers = fields.filter(({ type }) => type === "NUMBER");
  return (
    <div className="chart-form">
      <Select label="Show" value={chart.measure} options={(Object.entries(measures) as [Measure, string][]).filter(([key]) => key === "COUNT" || withNumbers.length > 0)}
        onPick={(value) => onChange({ ...chart, measure: value as Measure, of: value === "COUNT" ? null : chart.of ?? withNumbers.at(-1)!.key })} />
      {chart.measure !== "COUNT" && <Select label="of" value={chart.of ?? ""} options={withNumbers.map(({ key, label }) => [key, label])} onPick={(of) => onChange({ ...chart, of })} />}
      <Select label="for each" value={chart.by} options={fields.map(({ key, label }) => [key, label])} onPick={(by) => onChange({ ...chart, by })} />
    </div>
  );
}

export function ChartView({ data, name, onPick }: { data: ChartData; name: string; onPick?: (value: string) => void }) {
  if (data.points.length === 0) return <p className="quiet">There is nothing to draw: the column is empty.</p>;
  return (
    <figure className="chart">
      {data.kind === "VALUES" ? <Bars data={data} name={name} onPick={onPick} /> : <Columns data={data} name={name} />}
      {data.kind === "VALUES" && data.groups > data.points.length && <figcaption>The first {data.points.length} of {count(data.groups, "value")}.</figcaption>}
    </figure>
  );
}

function Bars({ data, name, onPick }: { data: ChartData; name: string; onPick?: (value: string) => void }) {
  const values = data.points.map(({ value }) => value ?? 0);
  const least = Math.min(0, ...values), most = Math.max(0, ...values), span = most - least || 1;
  return (
    <table className="bars"><caption className="hidden">{name}</caption>
      <thead className="hidden"><tr><th scope="col">Value</th><th scope="col">Bar</th><th scope="col">Result</th></tr></thead>
      <tbody>{data.points.map(({ label, value, rows, filter }) => (
        <tr key={filter ?? label} title={`${label}: ${value === null ? "no numbers" : number(value)}, ${count(rows, "row")}`}>
          <th scope="row">{onPick && filter !== null ? <button type="button" className="link" onClick={() => onPick(filter)}>{label}</button> : label}</th>
          <td aria-hidden="true"><span style={{ marginLeft: `${((Math.min(0, value ?? 0) - least) / span) * 100}%`, width: `${(Math.abs(value ?? 0) / span) * 100}%` }} /></td>
          <td>{value === null ? "–" : compact(value)}</td>
        </tr>
      ))}</tbody>
    </table>
  );
}

/** The distance between two lines: 1, 2 or 5 with zeros. */
function step(about: number) {
  const power = 10 ** Math.floor(Math.log10(about));
  return [1, 2, 5, 10].find((part) => part * power >= about * 0.999)! * power;
}

function Columns({ data, name }: { data: ChartData; name: string }) {
  const [chosen, setChosen] = useState<number | null>(null);
  const { points, kind } = data;
  const text = (label: string) => kind === "RANGES" ? label : period(label, kind);
  const values = points.map(({ value }) => value ?? 0);
  const most = Math.max(0, ...values), least = Math.min(0, ...values);
  const size = step((most - least || 1) / 4);
  const top = Math.ceil(most / size - 1e-9) * size || (least < 0 ? 0 : size), bottom = Math.floor(least / size + 1e-9) * size;
  const at = (value: number) => ((value - bottom) / (top - bottom)) * 100;
  const lines = Array.from({ length: Math.round((top - bottom) / size) + 1 }, (_, index) => Number((bottom + index * size).toPrecision(12)));
  const every = Math.ceil(points.length / (window.innerWidth < 640 ? 4 : 8));
  const point = chosen === null ? undefined : points[chosen];
  const say = (index: number) => { const { label, value, rows } = points[index]!; return `${text(label)}: ${value === null ? "no rows" : number(value)}${name.startsWith("Rows") ? "" : `, ${count(rows, "row")}`}`; };
  return (
    <>
      <p className="chart-say" aria-hidden="true">{point ? say(chosen!) : "Point at a column to read it."}</p>
      <div className="columns" role="slider" tabIndex={0} aria-label={`${name}. Use the arrow keys to read it.`} aria-valuemin={1} aria-valuemax={points.length} aria-valuenow={(chosen ?? 0) + 1} aria-valuetext={say(chosen ?? 0)}
        onPointerMove={(event) => { const area = event.currentTarget.querySelector(".plot")!.getBoundingClientRect(); setChosen(Math.min(points.length - 1, Math.max(0, Math.floor(((event.clientX - area.left) / area.width) * points.length)))); }}
        onPointerLeave={() => setChosen(null)} onBlur={() => setChosen(null)}
        onKeyDown={(event) => { const move = { ArrowLeft: -1, ArrowRight: 1 }[event.key]; if (move) { event.preventDefault(); setChosen(Math.min(points.length - 1, Math.max(0, (chosen ?? (move > 0 ? -1 : points.length)) + move))); } }}>
        <div className="scale">{lines.map((line) => <span key={line} style={{ bottom: `${at(line)}%` }}>{compact(line)}</span>)}</div>
        <div className="plot">
          {lines.map((line) => <i key={line} className={line === 0 ? "zero" : undefined} style={{ bottom: `${at(line)}%` }} />)}
          {points.map(({ label, value }, index) => <b key={label} className={index === chosen ? "chosen" : undefined} style={{ left: `${(index / points.length) * 100}%`, width: `${100 / points.length}%` }}><u style={{ bottom: `${at(Math.min(0, value ?? 0))}%`, height: `${(Math.abs(value ?? 0) / (top - bottom)) * 100}%` }} /></b>)}
        </div>
        <div className="names">{points.map(({ label }, index) => index % every === 0 && <span key={label} style={{ left: `${((index + 0.5) / points.length) * 100}%` }}>{kind === "RANGES" ? label.split(" to ")[0] : text(label)}</span>)}</div>
      </div>
      <details><summary>Show as a table</summary><div className="scroll" tabIndex={0} role="region" aria-label="The numbers of the chart"><table className="small"><tbody>{points.map(({ label, value, rows }) => <tr key={label}><th scope="row">{text(label)}</th><td className="is-number">{value === null ? "–" : number(value)}</td><td className="is-number">{count(rows, "row")}</td></tr>)}</tbody></table></div></details>
    </>
  );
}
