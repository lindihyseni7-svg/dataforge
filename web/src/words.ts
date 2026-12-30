import type { Cell, Measure, Rule, Step, Type } from "./api";

const numbers = new Intl.NumberFormat("en", { maximumFractionDigits: 2 });
const tiny = new Intl.NumberFormat("en", { maximumSignificantDigits: 3 });
const short = new Intl.NumberFormat("en", { notation: "compact", maximumFractionDigits: 1 });
export const number = (value: number) => (value !== 0 && Math.abs(value) < 0.1 ? tiny : numbers).format(value);
export const compact = (value: number) => Math.abs(value) >= 10_000 ? short.format(value) : number(value);
export const count = (value: number, one: string, many = `${one}s`) => `${numbers.format(value)} ${value === 1 ? one : many}`;

const day = new Intl.DateTimeFormat("en-GB", { day: "numeric", month: "short", year: "numeric", timeZone: "UTC" });
const moment = new Intl.DateTimeFormat("en-GB", { day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" });
const utc = new Intl.DateTimeFormat("en-GB", { day: "numeric", month: "short", year: "numeric", hour: "2-digit", minute: "2-digit", timeZone: "UTC" });
export const when = (time: string) => moment.format(new Date(time));

export function cell(value: Cell, type: Type) {
  if (value === null) return "";
  if (type === "DATE") return day.format(new Date(`${String(value)}T00:00:00Z`));
  if (type === "TIME") return utc.format(new Date(String(value)));
  if (type === "YES_NO") return value ? "Yes" : "No";
  // Numbers stay as they are: an order number with commas would be wrong.
  return String(value);
}

export function period(label: string, kind: string) {
  const date = new Date(`${label}T00:00:00Z`);
  return new Intl.DateTimeFormat("en-GB", { timeZone: "UTC", year: kind === "DAY" ? undefined : "numeric", month: kind === "YEAR" ? undefined : "short", day: kind === "DAY" ? "numeric" : undefined }).format(date);
}

export const types: Record<Type, string> = { TEXT: "Text", NUMBER: "Number", DATE: "Date", TIME: "Date and time", YES_NO: "Yes or no" };
export const measures: Record<Measure, string> = { COUNT: "Number of rows", SUM: "Sum", AVERAGE: "Average", LEAST: "Smallest", MOST: "Largest" };
export const schedules: [number | null, string][] = [[null, "Only when I ask"], [6, "Every 6 hours"], [24, "Every day"], [168, "Every week"]];

export function stepText({ kind, column, find, value }: Step) {
  const where = column ?? "all columns";
  switch (kind) {
    case "TRIM": return `Remove extra spaces in ${where}`;
    case "CASE": return `Write ${where} ${value === "UPPER" ? "IN CAPITALS" : value === "LOWER" ? "in small letters" : "With Capital Initials"}`;
    case "REPLACE": return `Replace “${find}” with “${value ?? ""}” in ${where}`;
    case "FILL": return `Write “${value}” where ${where} is empty`;
    case "KEEP": return find === "NOT_EMPTY" ? `Keep only rows with a ${where}` : `Keep only rows where ${where} ${find === "EQUALS" ? "is" : find === "NOT_EQUALS" ? "is not" : "contains"} “${value ?? ""}”`;
    case "DEDUPE": return column ? `Take out rows with the same ${column}` : "Take out rows that are there twice";
  }
}

export function ruleText({ kind, column, min, max, values }: Rule) {
  switch (kind) {
    case "REQUIRED": return `${column} must not be empty`;
    case "UNIQUE": return `${column} must be different in every row`;
    case "ONE_OF": return `${column} must be ${(values ?? []).join(" or ")}`;
    case "RANGE": return min === null ? `${column} must be at most ${max}` : max === null ? `${column} must be at least ${min}` : `${column} must be from ${min} to ${max}`;
  }
}
