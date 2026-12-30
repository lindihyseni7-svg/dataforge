import { keepPreviousData, useMutation, useQuery } from "@tanstack/react-query";
import { useEffect, useState } from "react";
import { useNavigate } from "react-router";
import { call, type Column, type Preview, type Recipe, type Rule, type RuleKind, type Step, type StepKind, type Type } from "../api";
import { Loading, Select, Wrong } from "../ui";
import { count, number, types } from "../words";

const steps: [StepKind, string][] = [["TRIM", "Remove extra spaces"], ["CASE", "Change capitals"], ["REPLACE", "Replace a text"], ["FILL", "Fill empty cells"], ["KEEP", "Keep only some rows"], ["DEDUPE", "Take out duplicates"]];
const rules: [RuleKind, string][] = [["REQUIRED", "Must not be empty"], ["UNIQUE", "Must be different in every row"], ["RANGE", "Must be in a range"], ["ONE_OF", "Must be one of"]];
const hasColumn = (kind: StepKind) => kind === "CASE" || kind === "FILL" || kind === "KEEP";

/** The numbers are only here to tell React which row is which. */
let last = 0;
type Keyed<T> = T & { key: number };
const keyed = <T,>(items: T[]): Keyed<T>[] => items.map((item) => ({ ...item, key: ++last }));

export function RecipeEditor({ id, saved, isFirst, onRun }: { id: string; saved: Recipe; isFirst: boolean; onRun: () => Promise<unknown> }) {
  const [columns, setColumns] = useState(saved.columns);
  const [stepList, setStepList] = useState(() => keyed(saved.steps));
  const [ruleList, setRuleList] = useState(() => keyed(saved.rules));
  const [onlyChanges, setOnlyChanges] = useState(true);
  const navigate = useNavigate();
  const recipe: Recipe = { columns, steps: stepList.map(({ kind, column, find, value }) => ({ kind, column, find, value })), rules: ruleList.map(({ kind, column, min, max, values }) => ({ kind, column, min, max, values })) };
  const text = JSON.stringify(recipe);
  const [asked, setAsked] = useState(text);
  useEffect(() => { const timer = setTimeout(() => setAsked(text), 350); return () => clearTimeout(timer); }, [text]);
  const preview = useQuery({ queryKey: ["preview", id, asked], queryFn: ({ signal }) => call<Preview>("POST", `/datasets/${id}/preview`, JSON.parse(asked), signal), placeholderData: keepPreviousData, retry: false });
  const run = useMutation({ mutationFn: () => call("PUT", `/datasets/${id}/recipe`, recipe), onSuccess: async () => { await onRun(); void navigate(`/desk/${id}`); } });

  const names = columns.map(({ name }) => [name, name] as const);
  const change = <T,>(list: Keyed<T>[], key: number, part: Partial<T>): Keyed<T>[] => list.map((item) => (item.key === key ? { ...item, ...part } : item));
  const setColumn = (name: string, part: Partial<Column>) => setColumns(columns.map((column) => (column.name === name ? { ...column, ...part } : column)));
  const setStep = (key: number, part: Partial<Step>) => setStepList(change(stepList, key, part));
  const setRule = (key: number, part: Partial<Rule>) => setRuleList(change(ruleList, key, part));
  const move = (index: number, by: number) => { const list = [...stepList]; list.splice(index + by, 0, ...list.splice(index, 1)); setStepList(list); };
  const fresh = asked === text && !preview.isPlaceholderData ? preview.data : undefined;

  return (
    <div className="recipe">
      <div className="editor">
        <section aria-labelledby="steps-name"><h2 id="steps-name">Corrections</h2><p className="quiet">They work from top to bottom.</p>
          <ol className="steps">{stepList.map(({ key, kind, column, find, value }, index) => (
            <li key={key}>
              <Select label="Correction" hideLabel value={kind} options={steps} onPick={(next) => setStep(key, { kind: next as StepKind, column: hasColumn(next as StepKind) ? column ?? columns[0]!.name : column, find: next === "KEEP" ? "EQUALS" : null, value: next === "CASE" ? "TITLE" : null })} />
              <Select label="In" value={column ?? ""} options={hasColumn(kind) ? names : [["", kind === "DEDUPE" ? "the whole row" : "all columns"], ...names]} onPick={(next) => setStep(key, { column: next || null })} />
              {kind === "CASE" && <Select label="As" value={value ?? "TITLE"} options={[["TITLE", "Capital Initials"], ["UPPER", "ALL CAPITALS"], ["LOWER", "small letters"]]} onPick={(next) => setStep(key, { value: next })} />}
              {kind === "KEEP" && <Select label="If it" value={find ?? "EQUALS"} options={[["EQUALS", "is"], ["NOT_EQUALS", "is not"], ["CONTAINS", "contains"], ["NOT_EMPTY", "is not empty"]]} onPick={(next) => setStep(key, { find: next })} />}
              {kind === "REPLACE" && <label className="field">Text<input value={find ?? ""} maxLength={200} onChange={(event) => setStep(key, { find: event.target.value })} /></label>}
              {(kind === "REPLACE" || kind === "FILL" || (kind === "KEEP" && find !== "NOT_EMPTY")) && <label className="field">{kind === "KEEP" ? "Value" : "New text"}<input value={value ?? ""} maxLength={200} onChange={(event) => setStep(key, { value: event.target.value })} /></label>}
              <p className="step-end"><span>{fresh && (kind === "DEDUPE" || kind === "KEEP" ? count(fresh.steps[index] ?? 0, "row") : count(fresh.steps[index] ?? 0, "cell"))}</span>
                <button type="button" className="link" disabled={index === 0} aria-label={`Move correction ${index + 1} up`} onClick={() => move(index, -1)}>↑</button><button type="button" className="link" disabled={index === stepList.length - 1} aria-label={`Move correction ${index + 1} down`} onClick={() => move(index, 1)}>↓</button>
                <button type="button" className="link" aria-label={`Remove correction ${index + 1}`} onClick={() => setStepList(stepList.filter((item) => item.key !== key))}>Remove</button></p>
            </li>
          ))}</ol>
          <button type="button" className="plain" disabled={stepList.length >= 30} onClick={() => setStepList([...stepList, ...keyed<Step>([{ kind: "TRIM", column: null, find: null, value: null }])])}>Add a correction</button>
        </section>

        <section aria-labelledby="rules-name"><h2 id="rules-name">Rules</h2><p className="quiet">A row that breaks one is set aside.</p>
          <ul className="steps">{ruleList.map(({ key, kind, column, min, max, values }, index) => (
            <li key={key}>
              <Select label="Column" hideLabel value={column} options={names} onPick={(next) => setRule(key, { column: next })} />
              <Select label="Rule" hideLabel value={kind} options={rules} onPick={(next) => setRule(key, { kind: next as RuleKind, min: next === "RANGE" ? 0 : null, max: null, values: next === "ONE_OF" ? [] : null })} />
              {kind === "RANGE" && <><label className="field">From<input type="number" step="any" value={min ?? ""} onChange={(event) => setRule(key, { min: event.target.value === "" ? null : Number(event.target.value) })} /></label><label className="field">To<input type="number" step="any" value={max ?? ""} onChange={(event) => setRule(key, { max: event.target.value === "" ? null : Number(event.target.value) })} /></label></>}
              {kind === "ONE_OF" && <label className="field wide">Values, with commas between<input defaultValue={(values ?? []).join(", ")} onChange={(event) => setRule(key, { values: event.target.value.split(",").map((part) => part.trim()).filter(Boolean) })} /></label>}
              <p className="step-end"><span>{fresh && count(fresh.rules[index] ?? 0, "row")}</span><button type="button" className="link" aria-label={`Remove rule ${index + 1}`} onClick={() => setRuleList(ruleList.filter((item) => item.key !== key))}>Remove</button></p>
            </li>
          ))}</ul>
          <button type="button" className="plain" disabled={ruleList.length >= 30} onClick={() => setRuleList([...ruleList, ...keyed<Rule>([{ kind: "REQUIRED", column: columns[0]!.name, min: null, max: null, values: null }])])}>Add a rule</button>
        </section>

        <section aria-labelledby="columns-name"><h2 id="columns-name">Columns</h2>
          <table className="column-list"><thead className="hidden"><tr><th scope="col">Keep</th><th scope="col">Name</th><th scope="col">Type</th></tr></thead><tbody>{columns.map(({ name, label, type, keep }) => (
            <tr key={name}><td><input type="checkbox" checked={keep} aria-label={`Keep ${name}`} onChange={(event) => setColumn(name, { keep: event.target.checked })} /></td>
              <td><input value={label} maxLength={80} disabled={!keep} aria-label={`New name of ${name}`} onChange={(event) => setColumn(name, { label: event.target.value })} /></td>
              <td><select value={type} disabled={!keep} aria-label={`Type of ${name}`} onChange={(event) => setColumn(name, { type: event.target.value as Type })}>{Object.entries(types).map(([value, words]) => <option key={value} value={value}>{words}</option>)}</select></td></tr>
          ))}</tbody></table>
        </section>
      </div>

      <section className="sheet" aria-labelledby="sheet-name">
        <div className="sheet-head"><h2 id="sheet-name">Proof sheet</h2><label className="check"><input type="checkbox" checked={onlyChanges} onChange={(event) => setOnlyChanges(event.target.checked)} />Only rows with corrections</label>
          <button type="button" disabled={run.isPending || !fresh} onClick={() => run.mutate()}>{isFirst ? "Make the table" : "Save and run"}</button></div>
        <Wrong problem={run.error ?? preview.error} />
        {preview.isPending ? <Loading /> : preview.data && <Sheet preview={preview.data} columns={columns} onlyChanges={onlyChanges} />}
      </section>
    </div>
  );
}

/** "TRUE" and "Yes" say the same, so that is not a correction. */
const isSame = (before: string, after: string, type: Type) => before === after || (type === "YES_NO" && before !== "") || (before !== "" && Number(before) === Number(after));

function Sheet({ preview, columns, onlyChanges }: { preview: Preview; columns: Column[]; onlyChanges: boolean }) {
  const shown = columns.map((column, index) => ({ ...column, index })).filter(({ keep }) => keep);
  const rows = preview.rows.filter(({ before, after }) => before.length === columns.length && (!onlyChanges || !after || shown.some(({ index, type }) => !isSame(before[index]!, after[index]!, type))));
  return (
    <>
      <p className="tally" role="status">{preview.read >= 5000 && "In the first 5,000 rows: "}<b>{number(preview.loaded)}</b> go into the table, <b>{number(preview.removed)}</b> are taken out, <b className={preview.rejected ? "bad" : undefined}>{number(preview.rejected)}</b> {preview.rejected === 1 ? "is" : "are"} set aside.</p>
      <div className="scroll tall" tabIndex={0} role="region" aria-label="Proof sheet">
        <table className="data marked"><thead><tr><th scope="col" className="is-number">Line</th>{shown.map(({ name, label, type }) => <th key={name} scope="col" className={type === "NUMBER" ? "is-number" : undefined}>{label}</th>)}</tr></thead>
          <tbody>{rows.map(({ line, state, reason, before, after }) => (
            <tr key={line} className={after ? undefined : "out"}><td className="is-number line">{line}{reason && <em>{state === "REMOVED" ? `${reason}, taken out` : reason}</em>}</td>
              {shown.map(({ name, index, type }) => <td key={name} className={type === "NUMBER" ? "is-number" : type === "TEXT" ? undefined : "is-exact"}>{!after || isSame(before[index]!, after[index]!, type) ? before[index] : <>{before[index] && <><del>{before[index]!.replace(/^\s+|\s+$|\s{2,}/g, (spaces) => "·".repeat(spaces.length))}</del> </>}<ins>{after[index]}</ins></>}</td>)}</tr>
          ))}</tbody></table>
        {rows.length === 0 && <p className="quiet">No corrections in the rows shown here.</p>}
      </div>
    </>
  );
}
