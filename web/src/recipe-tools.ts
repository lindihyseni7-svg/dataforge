import type { Column, Finding, Recipe, Rule, Step, StepKind } from "./api";

/** Cells first, then results, then whole rows. Hiding is always the last thing that happens. */
const order: StepKind[] = ["BLANK", "TRIM", "CASE", "SWAP", "REPLACE", "FILL", "MATH", "PART", "ROUND", "KEEP", "DEDUPE", "MASK"];
export const makes = (kind: StepKind) => kind === "MATH" || kind === "PART";
export const needsColumn = (kind: StepKind) => !["BLANK", "TRIM", "REPLACE", "DEDUPE"].includes(kind);
export const takesRows = (kind: StepKind) => kind === "KEEP" || kind === "DEDUPE";

const sameStep = (a: Step, b: Step) => a.kind === b.kind && (a.column ?? null) === (b.column ?? null) && (a.kind !== "SWAP" || a.find === b.find);
const sameRule = (a: Rule, b: Rule) => a.kind === b.kind && a.column === b.column;

/** The place where a step of this kind makes sense. */
export function placeFor(steps: Step[], kind: StepKind) {
  const place = steps.findIndex((step) => order.indexOf(step.kind) > order.indexOf(kind));
  return place < 0 ? steps.length : place;
}

/** Is this problem solved by the recipe? */
export function isSolved({ step, rule, hide, column }: Finding, recipe: Recipe) {
  if (step) return recipe.steps.some((one) => sameStep(one, step));
  if (rule) return recipe.rules.some((one) => sameRule(one, rule));
  return hide && recipe.columns.some(({ name, keep }) => name === column && !keep);
}

export function toggle(finding: Finding, recipe: Recipe): Recipe {
  const { step, rule, hide, column } = finding;
  const isOn = isSolved(finding, recipe);
  if (step) return { ...recipe, steps: isOn ? recipe.steps.filter((one) => !sameStep(one, step)) : recipe.steps.toSpliced(placeFor(recipe.steps, step.kind), 0, step) };
  if (rule) return { ...recipe, rules: isOn ? recipe.rules.filter((one) => !sameRule(one, rule)) : [...recipe.rules, rule] };
  return hide ? { ...recipe, columns: recipe.columns.map((one) => (one.name === column ? { ...one, keep: isOn } : one)) } : recipe;
}

/** A name that no column has yet. */
export function freshName(columns: Column[], wish: string) {
  const isTaken = (name: string) => columns.some((column) => column.name.toLowerCase() === name.toLowerCase() || column.label.toLowerCase() === name.toLowerCase());
  let name = wish;
  for (let number = 2; isTaken(name); number++) name = `${wish} ${number}`;
  return name;
}

/** Puts a new step into the recipe. Results get their own column. */
export function addStep(recipe: Recipe, kind: StepKind, at: number): Recipe {
  const { columns } = recipe;
  const first = columns.find(({ keep, made }) => keep && !made) ?? columns[0]!;
  const text = columns.find(({ keep, type, made }) => keep && !made && type === "TEXT") ?? first;
  const numbers = columns.filter(({ type, made }) => type === "NUMBER" && !made);
  const day = columns.find(({ type, made }) => (type === "DATE" || type === "TIME") && !made);
  const add = (step: Step, made?: Column) => ({ ...recipe, columns: made ? [...columns, made] : columns, steps: recipe.steps.toSpliced(at, 0, step) });
  if (kind === "MATH") {
    const name = freshName(columns, "Result");
    return add({ kind, column: name, find: (numbers.at(-1) ?? first).name, value: "DIVIDE", other: (numbers.at(-2) ?? numbers.at(-1) ?? first).name }, { name, label: name, type: "NUMBER", keep: true, made: true });
  }
  if (kind === "PART") {
    const name = freshName(columns, day ? "Month" : "First word");
    return add({ kind, column: name, find: (day ?? text).name, value: day ? "MONTH" : "FIRST", other: null }, { name, label: name, type: "TEXT", keep: true, made: true });
  }
  const column = kind === "ROUND" ? (numbers.at(-1) ?? first).name : needsColumn(kind) ? text.name : null;
  const value = { CASE: "TITLE", ROUND: "2", MASK: "HIDE", FILL: "Unknown", KEEP: "", SWAP: "" }[kind as string] ?? null;
  return add({ kind, column, find: kind === "KEEP" ? "NOT_EMPTY" : null, value });
}

/** Takes a step out, and with it the column that only it filled, and everything that needs that column. */
export function removeStep(recipe: Recipe, index: number): Recipe {
  const step = recipe.steps[index]!;
  const steps = recipe.steps.toSpliced(index, 1);
  if (!makes(step.kind)) return { ...recipe, steps };
  let next: Recipe = { columns: recipe.columns.filter(({ name }) => name !== step.column), steps, rules: recipe.rules.filter(({ column }) => column !== step.column) };
  for (;;) {
    const user = next.steps.findIndex((one) => one.column === step.column || (makes(one.kind) && (one.find === step.column || one.other === step.column)));
    if (user < 0) return next;
    next = removeStep(next, user);
  }
}

/** A calculated column gets its new name everywhere. */
export function renameMade(recipe: Recipe, from: string, to: string): Recipe {
  const now = <T extends string | null | undefined>(name: T) => (name === from ? to : name);
  return {
    columns: recipe.columns.map((column) => (column.name === from ? { ...column, name: to, label: to } : column)),
    steps: recipe.steps.map((step) => ({ ...step, column: now(step.column), ...(makes(step.kind) && { find: now(step.find), other: now(step.other) }) })),
    rules: recipe.rules.map((rule) => ({ ...rule, column: now(rule.column) })),
  };
}

export const moveStep = (recipe: Recipe, from: number, to: number): Recipe => ({ ...recipe, steps: recipe.steps.toSpliced(from, 1).toSpliced(to, 0, recipe.steps[from]!) });

/** How many rows are left after each step. */
export function rowsAfter(steps: Step[], counts: number[], read: number) {
  let left = read;
  return steps.map(({ kind }, index) => (takesRows(kind) ? (left -= counts[index] ?? 0) : left));
}

/** Where a column goes: the steps and rules that touch it, and the columns that are calculated from it. */
export function trace(recipe: Recipe, name: string) {
  const steps = recipe.steps.map((step, index) => ({ step, index })).filter(({ step }) => makes(step.kind) ? step.find === name || step.other === name || step.column === name : step.column === name || step.column === null);
  return { steps, rules: recipe.rules.filter(({ column }) => column === name), feeds: recipe.steps.filter((step) => makes(step.kind) && (step.find === name || step.other === name)).map(({ column }) => column!) };
}

/** A new step or rule often waits for a word from the user. Until then there is nothing to try. */
export function waitsFor({ steps, rules, columns }: Recipe): string | null {
  if (steps.some(({ kind, find }) => (kind === "SWAP" && !find?.trim()) || (kind === "REPLACE" && !find))) return "Write the text to look for.";
  if (steps.some(({ kind, value }) => kind === "FILL" && !value?.trim())) return "Write what goes into the empty cells.";
  if (steps.some(({ kind, find, value }) => kind === "KEEP" && (find === "MORE" || find === "LESS") && !value?.trim())) return "Write the number to compare with.";
  if (steps.some(({ kind, find, other }) => kind === "MATH" && [find, other].some((name) => columns.find((column) => column.name === name)?.type !== "NUMBER"))) return "This step needs two columns with numbers.";
  if (rules.some(({ kind, min, max }) => kind === "RANGE" && min === null && max === null)) return "Write a limit for the range.";
  if (rules.some(({ kind, values }) => kind === "ONE_OF" && !values?.length)) return "Write the values that are allowed.";
  return null;
}
