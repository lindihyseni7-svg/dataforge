import { useQuery } from "@tanstack/react-query";
import { useState } from "react";
import { call, isActive, type Column, type Run } from "../api";
import { Loading, Wrong } from "../ui";
import { count, number, ruleText, stepText, types, when } from "../words";

const startedBy = { FIRST: "New recipe", PERSON: "Loaded again", SCHEDULE: "By itself" };

export function RunList({ id, runs, columns }: { id: string; runs: Run[]; columns: Column[] }) {
  const [chosen, setChosen] = useState<string | null>(null);
  const run = runs.find((one) => one.id === chosen) ?? runs[0];
  if (!run) return <p className="quiet">Nothing has run yet.</p>;
  return (
    <div className="runs">
      <ol aria-label="Runs">{runs.map((one) => <li key={one.id}><button type="button" aria-pressed={one.id === run.id} onClick={() => setChosen(one.id)}><strong>{when(one.createdAt)}</strong><span>{startedBy[one.startedBy]}</span><span className={one.status === "FAILED" ? "bad" : undefined}>{one.status === "DONE" ? count(one.loaded, "row") : one.status === "FAILED" ? "Failed" : "Working…"}</span></button></li>)}</ol>
      <RunReport key={run.id} id={id} run={run} columns={columns} />
    </div>
  );
}

function RunReport({ id, run, columns }: { id: string; run: Run; columns: Column[] }) {
  const rejected = useQuery({ queryKey: ["rejected", run.id], queryFn: () => call<{ line: number; reason: string; cells: string[] }[]>("GET", `/datasets/${id}/runs/${run.id}/rejected`), enabled: run.rejected > 0, staleTime: Infinity });
  if (isActive(run.status)) return <Loading />;
  if (!run.report) return <p className="wrong">{run.problem}</p>;
  const { steps, rules, wrongTypes, profile } = run.report;
  // The recipe can have other columns now. Then their names would be wrong.
  const names = columns.length === rejected.data?.[0]?.cells.length ? columns.map(({ label }) => label) : null;
  return (
    <div>
      <dl className="sums">
        <div><dt>In the file</dt><dd>{number(run.read)}</dd></div><div><dt>Taken out</dt><dd>{number(run.removed)}</dd></div><div className={run.rejected ? "bad" : undefined}><dt>Set aside</dt><dd>{number(run.rejected)}</dd></div><div><dt>In the table</dt><dd>{number(run.loaded)}</dd></div>
      </dl>
      <h2>What was corrected</h2>
      {steps.length === 0 ? <p className="quiet">The recipe had no steps.</p> : <ul className="counts">{steps.map(({ step, count: changes }, index) => <li key={index}>{stepText(step)}<b>{step.kind === "DEDUPE" || step.kind === "KEEP" ? count(changes, "row") : count(changes, "cell")}</b></li>)}</ul>}
      <h2>What was set aside</h2>
      <ul className="counts"><li>The value doesn’t fit to its column<b>{count(wrongTypes, "row")}</b></li>{rules.map(({ rule, count: broken }, index) => <li key={index}>{ruleText(rule)}<b>{count(broken, "row")}</b></li>)}</ul>
      <Wrong problem={rejected.error} />
      {rejected.data && <div className="scroll" tabIndex={0} role="region" aria-label="Rows that were set aside"><table className="data"><thead><tr><th scope="col" className="is-number">Line</th><th scope="col">Reason</th>{names?.map((name, index) => <th key={index} scope="col">{name}</th>)}</tr></thead><tbody>{rejected.data.map(({ line, reason, cells }) => <tr key={line}><td className="is-number">{line}</td><td className="bad">{reason}</td>{names && cells.map((cell, index) => <td key={index}>{cell}</td>)}</tr>)}</tbody></table></div>}
      {run.rejected > (rejected.data?.length ?? run.rejected) && <p className="quiet">These are the first {rejected.data?.length}.</p>}
      <h2>The columns</h2>
      <div className="scroll" tabIndex={0} role="region" aria-label="The columns"><table className="data"><thead><tr><th scope="col">Column</th><th scope="col">Type</th><th scope="col" className="is-number">Filled</th><th scope="col" className="is-number">Different values</th><th scope="col">Smallest</th><th scope="col">Largest</th></tr></thead>
        <tbody>{profile.map(({ label, type, filled, different, least, most }) => <tr key={label}><th scope="row">{label}</th><td>{types[type]}</td><td className="is-number">{Math.floor((filled / run.loaded) * 1000) / 10}%</td><td className="is-number">{number(different)}</td><td>{least?.replace(/\.\d+(?=[+-]\d\d$)/, "")}</td><td>{most?.replace(/\.\d+(?=[+-]\d\d$)/, "")}</td></tr>)}</tbody></table></div>
    </div>
  );
}
