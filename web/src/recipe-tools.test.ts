import { expect, test } from "vitest";
import type { Column, Finding, Recipe, Step } from "./api";
import { addStep, isSolved, moveStep, removeStep, renameMade, rowsAfter, toggle, trace, waitsFor } from "./recipe-tools";

const column = (name: string, type: Column["type"] = "TEXT"): Column => ({ name, label: name, type, keep: true });
const step = (kind: Step["kind"], on: string | null = null, value: string | null = null): Step => ({ kind, column: on, find: null, value });
const recipe: Recipe = { columns: [column("City"), column("Pieces", "NUMBER"), column("Total", "NUMBER")], steps: [step("TRIM"), step("DEDUPE")], rules: [] };
const finding = (part: Partial<Finding>): Finding => ({ kind: "CAPITALS", level: "PROBLEM", column: "City", count: 1, examples: [], step: null, rule: null, hide: false, suggested: false, ...part });

test("a suggestion goes to the right place and comes out again", () => {
  const capitals = finding({ step: step("CASE", "City", "TITLE") });
  const next = toggle(capitals, recipe);
  expect(next.steps.map(({ kind }) => kind)).toEqual(["TRIM", "CASE", "DEDUPE"]);
  expect(isSolved(capitals, next)).toBe(true);
  expect(toggle(capitals, next)).toEqual(recipe);
  const empty = finding({ kind: "EMPTY_COLUMN", hide: true });
  expect(toggle(empty, recipe).columns[0]!.keep).toBe(false);
  expect(toggle(empty, toggle(empty, recipe))).toEqual(recipe);
});

test("a calculated column comes and goes with its step", () => {
  const one = addStep(recipe, "MATH", 1);
  expect(one.steps[1]).toMatchObject({ column: "Result", find: "Total", value: "DIVIDE", other: "Pieces" });
  const two = { ...one, steps: [...one.steps, step("ROUND", "Result", "2"), { ...step("MATH", "More", "ADD"), find: "Result", other: "Total" }], columns: [...one.columns, { ...column("More", "NUMBER"), made: true }], rules: [{ kind: "REQUIRED" as const, column: "Result", min: null, max: null, values: null }] };
  expect(trace(two, "Total").feeds).toEqual(["Result", "More"]);
  expect(renameMade(two, "Result", "Price").steps.map(({ column: name, find }) => name ?? find)).toEqual([null, "Price", null, "Price", "More"]);
  expect(renameMade(two, "Result", "Price").steps[4]!.find).toBe("Price");
  expect(removeStep(two, 1)).toEqual(recipe);
});

test("rows are counted along the way", () => {
  expect(rowsAfter([step("TRIM"), step("DEDUPE"), step("KEEP", "City")], [9, 5, 10], 100)).toEqual([100, 95, 85]);
  expect(moveStep(recipe, 1, 0).steps.map(({ kind }) => kind)).toEqual(["DEDUPE", "TRIM"]);
});

test("a step without its word is not tried yet", () => {
  const swap = addStep(recipe, "SWAP", 0);
  expect(waitsFor(recipe)).toBeNull();
  expect(waitsFor(swap)).toBe("Write the text to look for.");
  expect(waitsFor({ ...swap, steps: swap.steps.with(0, { ...swap.steps[0]!, find: "PZ" }) })).toBeNull();
  expect(waitsFor(addStep(recipe, "MATH", 0))).toBeNull();
  expect(waitsFor(addStep({ ...recipe, columns: [column("City")] }, "MATH", 0))).toBe("This step needs two columns with numbers.");
  expect(waitsFor({ ...recipe, rules: [{ kind: "ONE_OF", column: "City", min: null, max: null, values: [] }] })).toBe("Write the values that are allowed.");
});
