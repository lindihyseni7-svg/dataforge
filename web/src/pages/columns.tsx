import { useMutation } from "@tanstack/react-query";
import { useState } from "react";
import { Link } from "react-router";
import { call, type Detail, type Known } from "../api";
import { reach } from "./map";
import { trace } from "../recipe-tools";
import { Area, Wrong } from "../ui";
import { count, people, ruleText, stepText, types } from "../words";
import { useDatasets } from "./desk";

/** A dictionary of the columns. Each one shows its way from the file to everything that uses it. */
export function ColumnsPage({ dataset, onSaved }: { dataset: Detail; onSaved: () => Promise<unknown> }) {
  const { recipe, notes, known } = dataset;
  const [chosen, setChosen] = useState(recipe.columns[0]!.name);
  const about = new Map(known?.map((one): [string, Known] => [one.name, one]));
  return (
    <div className="dictionary">
      <ul aria-label="Columns">{recipe.columns.map(({ name, label, type, keep, made }) => <li key={name}><button type="button" aria-pressed={chosen === name} onClick={() => setChosen(name)}><strong>{keep ? label : name}</strong><span>{types[type]}{made && ", calculated"}{!keep && ", left out"}{about.get(name)?.personal && ", about people"}</span>{notes[name] && <small>{notes[name]}</small>}</button></li>)}</ul>
      <Way key={chosen} dataset={dataset} name={chosen} personal={about.get(chosen)?.personal ?? null} onSaved={onSaved} />
    </div>
  );
}

function Way({ dataset, name, personal, onSaved }: { dataset: Detail; name: string; personal: Known["personal"]; onSaved: () => Promise<unknown> }) {
  const { id, recipe, notes, fields, chart, usedBy, shareCode, origin } = dataset;
  const [text, setText] = useState(notes[name] ?? "");
  const save = useMutation({ mutationFn: () => call("PUT", `/datasets/${id}/notes`, { column: name, text }), onSuccess: onSaved });
  const all = useDatasets().data ?? [];
  const column = recipe.columns.find((one) => one.name === name)!;
  const { steps, rules, feeds } = trace(recipe, name);
  const key = fields?.find(({ label }) => label === column.label)?.key;
  const inChart = key !== undefined && (chart?.by === key || chart?.of === key);
  const isHidden = recipe.steps.some((step) => step.kind === "MASK" && step.column === name);
  const further = [...reach(id, all)].filter((one) => !usedBy.some((link) => link.id === one));
  const effects = [
    ...feeds.map((feed) => <>The calculated column <b>{feed}</b></>), ...rules.map((rule) => <>The rule “{ruleText(rule)}”</>), ...(inChart ? [<>The chart that is shown first</>] : []),
    ...(column.keep ? usedBy.map((link) => <>The dataset <Link to={`/desk/${link.id}`}>{link.name}</Link></>) : []), ...(column.keep ? further.map((one) => <>Further on, <Link to={`/desk/${one}`}>{all.find((item) => item.id === one)?.name}</Link></>) : []), ...(column.keep && shareCode ? [<>The public page</>] : []),
  ];
  return (
    <section aria-label={`About ${name}`}>
      <h2>{column.keep ? column.label : name}</h2>
      {personal && <p>{isHidden ? `It has ${people[personal]}, which are hidden in the table.` : `It has ${people[personal]}, and everybody with the table can read them.`} {!isHidden && column.keep && <Link to={`/desk/${id}/check`}>Hide them</Link>}</p>}
      <form onSubmit={(event) => { event.preventDefault(); save.mutate(); }}><Area label="What it means" rows={2} maxLength={300} value={text} placeholder="In euros, with tax" onChange={(event) => setText(event.target.value)} />
        <p className="row"><button type="submit" className="plain small" disabled={save.isPending || text === (notes[name] ?? "")}>Save</button><span role="status">{save.isSuccess && text === (notes[name] ?? "") && "Saved."}</span></p><Wrong problem={save.error} /></form>
      <h3>Its way</h3>
      <ol className="way">
        <li><b>{column.made ? "Calculated here" : origin.kind === "JOIN" ? "From the two datasets" : "From the source"}</b>{!column.made && <span>“{name}”</span>}</li>
        {steps.map(({ step, index }) => <li key={index}><b>Step {index + 1}</b><span>{stepText(step)}</span></li>)}
        {column.keep ? <li><b>In the table</b><span>“{column.label}”, {types[isHidden ? "TEXT" : column.type].toLowerCase()}</span></li> : <li><b>Left out</b><span>It is not in the table</span></li>}
      </ol>
      <h3>If it changes or goes away</h3>
      {effects.length === 0 ? <p className="quiet">Nothing else needs it.</p> : <><p className="quiet">{count(effects.length, "thing")} would notice:</p><ul className="effects">{effects.map((effect, index) => <li key={index}>{effect}</li>)}</ul></>}
    </section>
  );
}
