import { keepPreviousData, useMutation, useQuery } from "@tanstack/react-query";
import { ArrowLeft, ArrowRight, Play, Trash2, Undo2 } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { useNavigate } from "react-router";
import { call, type Column, type Detail, type Preview, type Recipe, type Rule, type RuleKind, type Step, type StepKind, type Type } from "../api";
import { Canvas, rulesIcon, sourceIcons, stepIcons, tableIcon, type Node } from "../canvas";
import { addStep, makes, moveStep, needsColumn, removeStep, renameMade, rowsAfter, takesRows, waitsFor } from "../recipe-tools";
import { Loading, Select, Wrong } from "../ui";
import { compare, count, formatName, masks, number, originText, partNames, ruleText, signs, sources, stepNames, stepText, types } from "../words";

const ruleNames: [RuleKind, string][] = [["REQUIRED", "Must not be empty"], ["UNIQUE", "Must be different in every row"], ["RANGE", "Must be in a range"], ["ONE_OF", "Must be one of"]];
const about: Record<StepKind, string> = {
  BLANK: "“n/a”, “-”, “none” and similar words become empty", TRIM: "At the start, at the end and twice in the middle", CASE: "PEJA, peja and Peja become the same", SWAP: "One whole value becomes another one", REPLACE: "A part of the text becomes another one", FILL: "Write something where nothing is",
  ROUND: "Fewer decimals", MATH: "Two columns with +, −, × or ÷", PART: "Month, day of the week, first word, domain", KEEP: "Only rows that fit to a condition", DEDUPE: "The same row, or the same value in a column", MASK: "Only a part, a code or nothing can be read",
};
type Chosen = { kind: "source" } | { kind: "step"; at: number } | { kind: "rules" } | { kind: "table" } | { kind: "new"; at: number };
const idOf = (chosen: Chosen) => chosen.kind === "step" ? `step ${chosen.at}` : chosen.kind;

/** What the canvas shows. The start page uses it too. */
export function nodesOf(recipe: Recipe, source: Pick<Node, "icon" | "title" | "detail">, tally: { read: number; removed: number; rejected: number; loaded: number; steps: number[] } | undefined, isStart = false): Node[] {
  const after = tally && rowsAfter(recipe.steps, tally.steps, tally.read);
  return [
    { id: "source", ...source, rows: tally?.read },
    ...recipe.steps.map((step, index): Node => {
      const times = tally?.steps[index];
      return { id: `step ${index}`, step: index, icon: stepIcons[step.kind], title: stepNames[step.kind], detail: makes(step.kind) ? stepText(step) : step.column ?? (step.kind === "DEDUPE" ? "The whole row" : "All columns"), rows: after?.[index],
        ...(times !== undefined && (takesRows(step.kind) ? times > 0 && { lost: `${number(times)} out` } : { result: count(times, "cell") })) };
    }),
    { id: "rules", icon: rulesIcon, title: "Check", detail: recipe.rules.length === 0 ? "Only the types" : `${count(recipe.rules.length, "rule")} and the types`, rows: tally?.loaded, ...(tally && tally.rejected > 0 && { lost: `${number(tally.rejected)} set aside` }) },
    { id: "table", icon: tableIcon, title: isStart ? "Clean table" : "Table", detail: count(recipe.columns.filter(({ keep }) => keep).length, "column"), ...(tally && { result: count(tally.loaded, "row") }) },
  ];
}

export function Pipeline({ dataset, onRun }: { dataset: Detail; onRun: () => Promise<unknown> }) {
  const { id, origin, file, loadedAt } = dataset;
  const [recipe, setRecipe] = useState(dataset.recipe);
  const [past, setPast] = useState<Recipe[]>([]);
  const [chosen, setChosen] = useState<Chosen>({ kind: "rules" });
  const [show, setShow] = useState<"changes" | "lost" | "all">("changes");
  const side = useRef<HTMLElement>(null);
  const navigate = useNavigate();
  const text = JSON.stringify(recipe);
  const [asked, setAsked] = useState(text);
  useEffect(() => { const timer = setTimeout(() => setAsked(text), 350); return () => clearTimeout(timer); }, [text]);
  const preview = useQuery({ queryKey: ["preview", id, file.fetchedAt, asked], queryFn: ({ signal }) => call<Preview>("POST", `/datasets/${id}/preview`, JSON.parse(asked), signal), placeholderData: keepPreviousData, retry: false, enabled: waitsFor(JSON.parse(asked) as Recipe) === null });
  const wait = waitsFor(recipe);
  const run = useMutation({ mutationFn: () => call("PUT", `/datasets/${id}/recipe`, recipe), onSuccess: async () => { await onRun(); void navigate(`/desk/${id}`); } });
  const draft = useMutation({ mutationFn: () => call("PUT", `/datasets/${id}/draft`, recipe), onSuccess: onRun });
  const fresh = asked === text && !preview.isPlaceholderData ? preview.data : undefined;

  // Letters in one field are one change, so "Undo" takes back a word and not a letter.
  const lastChange = useRef({ what: "", at: 0 });
  const change = (next: Recipe, what = "") => {
    const now = Date.now();
    if (what === "" || lastChange.current.what !== what || now - lastChange.current.at > 1500) setPast([...past.slice(-49), recipe]);
    lastChange.current = { what, at: now };
    setRecipe(next);
  };
  const undo = () => { const before = past.at(-1); if (!before) return; setRecipe(before); setPast(past.slice(0, -1)); if (chosen.kind === "step" && chosen.at >= before.steps.length) setChosen({ kind: "rules" }); };
  const choose = (next: Chosen) => { setChosen(next); if (window.innerWidth < 1100) requestAnimationFrame(() => side.current?.scrollIntoView({ block: "nearest", behavior: matchMedia("(prefers-reduced-motion: reduce)").matches ? "auto" : "smooth" })); };
  const setStep = (at: number, part: Partial<Step>, what?: string) => change({ ...recipe, steps: recipe.steps.with(at, { ...recipe.steps[at]!, ...part }) }, what);
  const step = chosen.kind === "step" ? recipe.steps[chosen.at] : undefined;

  return (
    <div className="pipeline">
      <div className="tools">
        <button type="button" className="plain small" disabled={past.length === 0} onClick={undo}><Undo2 aria-hidden="true" size={16} />Undo</button>
        <button type="button" className="plain small" disabled={draft.isPending || wait !== null || text === JSON.stringify(dataset.recipe)} onClick={() => draft.mutate()}>Save for later</button>
        <p role="status">{wait ?? (preview.error ? "It doesn’t work like this." : !fresh ? "Trying it…" : <>{fresh.read >= 5000 && "In the first 5,000 rows: "}<b>{number(fresh.loaded)}</b> go into the table, <b>{number(fresh.removed)}</b> {fresh.removed === 1 ? "is" : "are"} taken out, <b>{number(fresh.rejected)}</b> {fresh.rejected === 1 ? "is" : "are"} set aside.</>)}</p>
        <button type="button" disabled={run.isPending || !fresh || wait !== null} onClick={() => run.mutate()}><Play aria-hidden="true" size={16} />{loadedAt ? "Save and run" : "Make the table"}</button>
      </div>
      <Wrong problem={run.error ?? draft.error ?? preview.error} />

      <div className="bench">
        <Canvas nodes={nodesOf(recipe, { icon: sourceIcons[origin.kind], title: sources[origin.kind], detail: file.part ?? originText(origin) }, fresh)} chosen={idOf(chosen)} isBusy={!fresh && !wait && !preview.error}
          onChoose={(picked) => choose(picked.startsWith("step ") ? { kind: "step", at: Number(picked.slice(5)) } : { kind: picked as "source" | "rules" | "table" })}
          onInsert={(at) => choose({ kind: "new", at })} onMove={(from, to) => { change(moveStep(recipe, from, to)); setChosen({ kind: "step", at: to }); }} />
        <section ref={side} className="inspector" aria-live="polite" aria-label="The chosen part">
          {chosen.kind === "new" ? <><h2>Add a step</h2><ul className="kinds">{(Object.keys(stepNames) as StepKind[]).map((kind) => { const Icon = stepIcons[kind]; return <li key={kind}><button type="button" onClick={() => { change(addStep(recipe, kind, chosen.at)); setChosen({ kind: "step", at: chosen.at }); }}><Icon aria-hidden="true" size={18} /><strong>{stepNames[kind]}</strong><small>{about[kind]}</small></button></li>; })}</ul></>
            : step && chosen.kind === "step" ? <>
              <h2>{stepNames[step.kind]}</h2><p className="quiet">{about[step.kind]}.</p>
              <StepForm key={chosen.at} step={step} columns={recipe.columns} onChange={(part, what) => setStep(chosen.at, part, what)} onRename={(to) => change(renameMade(recipe, step.column!, to), "name")} />
              <p className="row side-end">
                <button type="button" className="plain small" disabled={chosen.at === 0} onClick={() => { change(moveStep(recipe, chosen.at, chosen.at - 1)); setChosen({ kind: "step", at: chosen.at - 1 }); }}><ArrowLeft aria-hidden="true" size={16} />Earlier</button>
                <button type="button" className="plain small" disabled={chosen.at === recipe.steps.length - 1} onClick={() => { change(moveStep(recipe, chosen.at, chosen.at + 1)); setChosen({ kind: "step", at: chosen.at + 1 }); }}>Later<ArrowRight aria-hidden="true" size={16} /></button>
                <button type="button" className="plain small" onClick={() => { change(removeStep(recipe, chosen.at)); setChosen({ kind: "rules" }); }}><Trash2 aria-hidden="true" size={16} />Remove step</button></p></>
            : chosen.kind === "source" ? <><h2>{sources[origin.kind]}</h2><dl className="facts"><div><dt>From</dt><dd>{originText(origin)}</dd></div><div><dt>Format</dt><dd>{formatName(file.format)}</dd></div>{file.part && <div><dt>Table</dt><dd>{file.part}</dd></div>}<div><dt>Size</dt><dd>{number(Math.max(1, Math.round(file.size / 1024)))} KB</dd></div><div><dt>Columns</dt><dd>{recipe.columns.filter(({ made }) => !made).length}</dd></div></dl></>
            : chosen.kind === "table" ? <Columns columns={recipe.columns} onChange={(name, part) => change({ ...recipe, columns: recipe.columns.map((column) => (column.name === name ? { ...column, ...part } : column)) }, `column ${name} ${Object.keys(part)[0]}`)} />
            : <Rules recipe={recipe} counts={fresh?.rules} wrongTypes={fresh?.wrongTypes} onChange={(rules, what) => change({ ...recipe, rules }, what)} />}
        </section>
      </div>

      <section aria-labelledby="sheet-name">
        <div className="sheet-head"><h2 id="sheet-name">Before and after</h2>
          <div className="choice" role="group" aria-label="Rows to show">{([["changes", "Changed"], ["lost", "Taken out or set aside"], ["all", "All"]] as const).map(([key, name]) => <button key={key} type="button" aria-pressed={show === key} onClick={() => setShow(key)}>{name}</button>)}</div></div>
        {preview.isPending ? <Loading /> : preview.data && <Sheet preview={preview.data} columns={recipe.columns} show={show} />}
      </section>
    </div>
  );
}

function StepForm({ step: { kind, column, find, value, other }, columns, onChange, onRename }: { step: Step; columns: Column[]; onChange: (part: Partial<Step>, what?: string) => void; onRename: (name: string) => void }) {
  const names = columns.map(({ name }) => [name, name] as const);
  const numbers = columns.filter(({ type, name }) => type === "NUMBER" && name !== column).map(({ name }) => [name, name] as const);
  const [name, setName] = useState(column ?? "");
  const isTaken = name !== column && columns.some((one) => one.name.toLowerCase() === name.trim().toLowerCase());
  const letters = (label: string, key: "find" | "value") => <label className="field">{label}<input value={(key === "find" ? find : value) ?? ""} maxLength={200} onChange={(event) => onChange({ [key]: event.target.value }, key)} /></label>;
  if (makes(kind)) return (
    <>
      <label className="field">Name of the new column<input value={name} maxLength={80} aria-invalid={isTaken || !name.trim()} onChange={(event) => { const next = event.target.value; setName(next); if (next.trim() && !columns.some((one) => one.name !== column && one.name.toLowerCase() === next.trim().toLowerCase())) onRename(next.trim()); }} />{isTaken && <small className="bad">Another column has this name.</small>}</label>
      {kind === "MATH" ? <div className="sum"><Select label="Take" value={find ?? ""} options={numbers} onPick={(next) => onChange({ find: next })} /><Select label="Do" value={value ?? "ADD"} options={Object.entries(signs)} onPick={(next) => onChange({ value: next })} /><Select label="With" value={other ?? ""} options={numbers} onPick={(next) => onChange({ other: next })} /></div>
        : <><Select label="Take from" value={find ?? ""} options={names.filter(([one]) => one !== column)} onPick={(next) => onChange({ find: next })} /><Select label="Which part" value={value ?? "MONTH"} options={Object.entries(partNames)} onPick={(next) => onChange({ value: next })} /></>}
    </>
  );
  return (
    <>
      <Select label="Column" value={column ?? ""} options={needsColumn(kind) ? names : [["", kind === "DEDUPE" ? "The whole row" : "All columns"], ...names]} onPick={(next) => onChange({ column: next || null })} />
      {kind === "CASE" && <Select label="Write it" value={value ?? "TITLE"} options={[["TITLE", "With Capital Initials"], ["UPPER", "IN CAPITALS"], ["LOWER", "in small letters"]]} onPick={(next) => onChange({ value: next })} />}
      {kind === "KEEP" && <Select label="Keep the row if it" value={find ?? "EQUALS"} options={Object.entries(compare)} onPick={(next) => onChange({ find: next, ...((next === "MORE" || next === "LESS") && !Number(value) && { value: "0" }) })} />}
      {kind === "MASK" && <Select label="How" value={value ?? "HIDE"} options={Object.entries(masks)} onPick={(next) => onChange({ value: next })} />}
      {kind === "ROUND" && <Select label="Decimals" value={value ?? "2"} options={["0", "1", "2", "3", "4", "5", "6"].map((one) => [one, one])} onPick={(next) => onChange({ value: next })} />}
      {(kind === "REPLACE" || kind === "SWAP") && letters(kind === "SWAP" ? "Wrong value" : "Text", "find")}
      {(kind === "REPLACE" || kind === "SWAP" || kind === "FILL" || (kind === "KEEP" && find !== "NOT_EMPTY")) && letters(kind === "KEEP" ? "Value" : kind === "SWAP" ? "Right value" : "New text", "value")}
    </>
  );
}

/** The numbers are only here to tell React which rule is which. */
function Rules({ recipe: { rules, columns }, counts, wrongTypes, onChange }: { recipe: Recipe; counts: number[] | undefined; wrongTypes: number | undefined; onChange: (rules: Rule[], what?: string) => void }) {
  const names = columns.map(({ name }) => [name, name] as const);
  const set = (index: number, part: Partial<Rule>, what?: string) => onChange(rules.with(index, { ...rules[index]!, ...part }), what);
  const limit = (index: number, key: "min" | "max", label: string) => <label className="field">{label}<input type="number" step="any" value={rules[index]![key] ?? ""} onChange={(event) => set(index, { [key]: event.target.value === "" ? null : Number(event.target.value) }, `${key} ${index}`)} /></label>;
  return (
    <>
      <h2>Check</h2><p className="quiet">A row that breaks a rule is not deleted. It is set aside with the reason.</p>
      <p className="rule-line">Every value has to fit the type of its column.{wrongTypes !== undefined && <b>{count(wrongTypes, "row")}</b>}</p>
      <ul className="rules">{rules.map((rule, index) => (
        <li key={`${index} ${rules.length}`}>
          <Select label="Column" hideLabel value={rule.column} options={names} onPick={(next) => set(index, { column: next })} />
          <Select label="Rule" hideLabel value={rule.kind} options={ruleNames} onPick={(next) => set(index, { kind: next as RuleKind, min: next === "RANGE" ? 0 : null, max: null, values: next === "ONE_OF" ? [] : null })} />
          {rule.kind === "RANGE" && <div className="two">{limit(index, "min", "From")}{limit(index, "max", "To")}</div>}
          {rule.kind === "ONE_OF" && <label className="field">Values, with commas between<input defaultValue={(rule.values ?? []).join(", ")} onChange={(event) => set(index, { values: event.target.value.split(",").map((part) => part.trim()).filter(Boolean) }, `values ${index}`)} /></label>}
          <p className="rule-line"><button type="button" className="link" aria-label={`Remove the rule: ${ruleText(rule)}`} onClick={() => onChange(rules.toSpliced(index, 1))}>Remove</button>{counts?.[index] !== undefined && <b>{count(counts[index], "row")}</b>}</p>
        </li>
      ))}</ul>
      <button type="button" className="plain small" disabled={rules.length >= 30} onClick={() => onChange([...rules, { kind: "REQUIRED", column: columns[0]!.name, min: null, max: null, values: null }])}>Add a rule</button>
    </>
  );
}

const Columns = ({ columns, onChange }: { columns: Column[]; onChange: (name: string, part: Partial<Column>) => void }) => (
  <>
    <h2>Table</h2><p className="quiet">Choose the columns, their names and their types.</p>
    <ul className="column-list">{columns.map(({ name, label, type, keep, made }) => (
      <li key={name}><input type="checkbox" checked={keep} aria-label={`Keep ${name}`} onChange={(event) => onChange(name, { keep: event.target.checked })} />
        <input value={label} maxLength={80} disabled={!keep} aria-label={`New name of ${name}`} title={made ? "Calculated" : `“${name}” in the file`} onChange={(event) => onChange(name, { label: event.target.value })} />
        <select value={type} disabled={!keep} aria-label={`Type of ${name}`} onChange={(event) => onChange(name, { type: event.target.value as Type })}>{Object.entries(types).map(([value, words]) => <option key={value} value={value}>{words}</option>)}</select></li>
    ))}</ul>
  </>
);

/** "TRUE" and "Yes" say the same, so that is not a change. */
const isSame = (before: string, after: string, type: Type) => before === after || (type === "YES_NO" && before !== "") || (before !== "" && Number(before) === Number(after));

function Sheet({ preview, columns, show }: { preview: Preview; columns: Column[]; show: "changes" | "lost" | "all" }) {
  const shown = columns.map((column, index) => ({ ...column, index })).filter(({ keep }) => keep);
  const rows = preview.rows.filter(({ before, after }) => before.length === columns.length && (show === "all" || !after || (show === "changes" && shown.some(({ index, type }) => !isSame(before[index]!, after[index]!, type)))));
  return (
    <div className="scroll tall" tabIndex={0} role="region" aria-label="Before and after">
      <table className="data marked"><thead><tr><th scope="col" className="is-number">Line</th>{shown.map(({ name, label, type, made }) => <th key={name} scope="col" className={type === "NUMBER" ? "is-number" : undefined}>{label}{made && <small>calculated</small>}</th>)}</tr></thead>
        <tbody>{rows.map(({ line, state, reason, before, after }) => (
          <tr key={line} className={after ? undefined : "out"}><td className="is-number line">{line}{reason && <em>{state === "REMOVED" ? `${reason}, taken out` : reason}</em>}</td>
            {shown.map(({ name, index, type }) => <td key={name} className={type === "NUMBER" ? "is-number" : type === "TEXT" ? undefined : "is-exact"}>{!after || isSame(before[index]!, after[index]!, type) ? before[index] : <>{before[index] && <><del>{before[index]!.replace(/^\s+|\s+$|\s{2,}/g, (spaces) => "·".repeat(spaces.length))}</del> </>}{after[index] && <ins>{after[index]}</ins>}</>}</td>)}</tr>
        ))}</tbody></table>
      {rows.length === 0 && <p className="quiet">{show === "lost" ? "Every row goes into the table." : "Nothing changes in the rows shown here."}</p>}
    </div>
  );
}
