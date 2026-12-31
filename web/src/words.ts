import type { Cell, Change, EventKind, Finding, Measure, Origin, Personal, Rule, SourceKind, Step, StepKind, Type } from "./api";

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
export const schedules: [number | null, string][] = [[null, "Only when I ask"], [1, "Every hour"], [6, "Every 6 hours"], [24, "Every day"], [168, "Every week"]];

export const sources: Record<SourceKind, string> = { FILE: "File", PASTE: "Pasted text", SAMPLE: "Example file", ADDRESS: "Web address", API: "API", DATABASE: "PostgreSQL", JOIN: "Two datasets" };
export const formats: Record<string, string> = { EXCEL: "Excel" };
export const formatName = (format: string) => formats[format] ?? format;
export const every = (hours: number) => hours === 1 ? "every hour" : hours === 24 ? "every day" : hours === 168 ? "every week" : `every ${hours} hours`;

export function originText({ kind, file, address, host, table, leftKey, rightKey }: Origin) {
  switch (kind) {
    case "FILE": case "SAMPLE": return file ?? "A file";
    case "PASTE": return "Pasted text";
    case "ADDRESS": case "API": return address ?? "";
    case "DATABASE": return `${table} at ${host}`;
    case "JOIN": return `${leftKey} = ${rightKey}`;
  }
}

export const stepNames: Record<StepKind, string> = { BLANK: "Empty the “n/a”", TRIM: "Trim spaces", CASE: "Change capitals", SWAP: "Correct a value", REPLACE: "Replace a text", FILL: "Fill empty cells", ROUND: "Round numbers", MATH: "Calculate a column", PART: "Take a part", KEEP: "Keep some rows", DEDUPE: "Take out duplicates", MASK: "Hide personal data" };
export const signs: Record<string, string> = { ADD: "+", SUBTRACT: "−", MULTIPLY: "×", DIVIDE: "÷" };
export const partNames: Record<string, string> = { YEAR: "Year", MONTH: "Month", WEEKDAY: "Day of the week", FIRST: "First word", LAST: "Last word", DOMAIN: "Domain of an email or address" };
export const masks: Record<string, string> = { HIDE: "Hide everything", LAST: "Show the last 4", INITIALS: "Only initials", CODE: "A code, the same for the same value" };
export const compare: Record<string, string> = { EQUALS: "is", NOT_EQUALS: "is not", CONTAINS: "contains", NOT_EMPTY: "is not empty", MORE: "is more than", LESS: "is less than" };

export function stepText({ kind, column, find, value, other }: Step) {
  const where = column ?? "all columns";
  switch (kind) {
    case "BLANK": return `Empty cells that say “n/a” or “-” in ${where}`;
    case "TRIM": return `Remove extra spaces in ${where}`;
    case "CASE": return `Write ${where} ${value === "UPPER" ? "IN CAPITALS" : value === "LOWER" ? "in small letters" : "With Capital Initials"}`;
    case "SWAP": return `Write “${value ?? ""}” where ${where} is “${find}”`;
    case "REPLACE": return `Replace “${find}” with “${value ?? ""}” in ${where}`;
    case "FILL": return `Write “${value}” where ${where} is empty`;
    case "ROUND": return `Round ${where} to ${count(Number(value), "decimal")}`;
    case "MATH": return `${where} = ${find} ${signs[value ?? "ADD"]} ${other}`;
    case "PART": return `${where} = ${(partNames[value ?? ""] ?? "").toLowerCase()} of ${find}`;
    case "KEEP": return find === "NOT_EMPTY" ? `Keep only rows with a ${where}` : `Keep only rows where ${where} ${compare[find ?? "EQUALS"]} “${value ?? ""}”`;
    case "DEDUPE": return column ? `Take out rows with the same ${column}` : "Take out rows that are there twice";
    case "MASK": return value === "CODE" ? `Write a code instead of ${where}` : value === "LAST" ? `Show only the last 4 of ${where}` : value === "INITIALS" ? `Show only the initials of ${where}` : `Hide ${where}`;
  }
}

export const people: Record<Personal, string> = { EMAIL: "emails", PHONE: "phone numbers", IBAN: "bank accounts", CARD: "card numbers", IP: "addresses of computers", NAME: "names of people", ADDRESS: "home addresses", BIRTHDAY: "birthdays", NATIONAL_ID: "personal numbers" };

/** What was found, and what the suggested change does. */
export function findingText({ kind, column, count: times, examples, step, rule }: Finding): { title: string; fix: string } {
  const list = examples.map((one) => `“${one.replace(/^\s+|\s+$|\s{2,}/g, (spaces) => "·".repeat(spaces.length))}”`).join(", ");
  switch (kind) {
    case "NOTHING": return { title: `${count(times, "cell")} ${times === 1 ? "says" : "say"} “n/a”, “-” or something like it`, fix: "Make them really empty" };
    case "SPACES": return { title: `${count(times, "cell")} with extra spaces, such as ${list}`, fix: "Remove the spaces" };
    case "DUPLICATES": return { title: `${count(times, "row")} ${times === 1 ? "is" : "are"} there twice`, fix: "Take the second one out" };
    case "EMPTY_COLUMN": return { title: `${column} is empty in every row`, fix: "Leave the column out" };
    case "CAPITALS": return { title: `${column} is written in different ways: ${list}`, fix: step?.value === "UPPER" ? "Write all in capitals" : step?.value === "LOWER" ? "Write all in small letters" : "Write all With Capital Initials" };
    case "SIMILAR": return { title: `${column}: “${examples[0]}” looks like “${examples[1]}” (${count(times, "row")})`, fix: `Change it to “${examples[1]}”` };
    case "WRONG": return { title: `${column}: ${count(times, "value")} ${times === 1 ? "doesn’t" : "don’t"} fit, such as ${list}`, fix: "These rows are set aside with the reason, so you can correct the source" };
    case "MIXED": return { title: `${column} is written in different ways, such as ${list}`, fix: "All of them are read and saved in one way" };
    case "UNCLEAR": return { title: `${column}: ${count(times, "date")} could be read in two ways, such as 03/04`, fix: "DataForge reads the day first. Look at some of them" };
    case "GAPS": return { title: `${column} is empty in ${count(times, "row")}`, fix: "Set these rows aside" };
    case "KEY": return { title: times > 0 ? `${column} looks like a number for each row, but ${count(times, "time")} it repeats` : `${column} looks like a number for each row`, fix: "Allow each value only once" };
    case "FAR": return { title: `${column}: ${list} ${times === 1 ? "is" : "are"} far away from the others`, fix: `Set aside what is ${[rule?.min != null && `less than ${number(rule.min)}`, rule?.max != null && `more than ${number(rule.max)}`].filter(Boolean).join(" or ")}` };
    case "CONSTANT": return { title: `${column} says ${list} in every row`, fix: "Leave the column out" };
    default: return { title: `${column} has ${people[kind]}`, fix: step ? stepText(step) : "" };
  }
}

export function changeText({ kind, column, to, was, is }: Change) {
  switch (kind) {
    case "ADDED": return `${column} is new`;
    case "REMOVED": return `${column} is gone`;
    case "RENAMED": return `${column} is called ${to} now`;
    case "TYPE": return `${column} was ${types[was!].toLowerCase()} and is ${types[is!].toLowerCase()} now`;
  }
}

export const events: Record<EventKind, string> = { CREATED: "Created", RECIPE: "Pipeline changed", SETTINGS: "Settings changed", NEW_FILE: "New version of the file", COLUMNS: "Columns matched again", SHARED: "Public page made", UNSHARED: "Public page removed", EXPORTED: "Downloaded", DELETED: "Deleted", STOPPED: "Stopped by the quality limit" };

/** The words for a score. The limits are in the README too. */
export const grade = (score: number) => score >= 98 ? "Clean" : score >= 90 ? "Good" : score >= 75 ? "Needs work" : "Raw";

export function ruleText({ kind, column, min, max, values }: Rule) {
  switch (kind) {
    case "REQUIRED": return `${column} must not be empty`;
    case "UNIQUE": return `${column} must be different in every row`;
    case "ONE_OF": return `${column} must be ${(values ?? []).join(" or ")}`;
    case "RANGE": return min === null ? `${column} must be at most ${max}` : max === null ? `${column} must be at least ${min}` : `${column} must be from ${min} to ${max}`;
  }
}
