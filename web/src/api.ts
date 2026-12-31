import { useQuery } from "@tanstack/react-query";

export class Problem extends Error {
  constructor(readonly status: number, message: string) { super(message); }
}

export async function call<T>(method: string, path: string, body?: unknown, signal?: AbortSignal): Promise<T> {
  let response: Response;
  try {
    const isForm = body instanceof FormData;
    response = await fetch(`/api${path}`, { method, signal, headers: body === undefined || isForm ? {} : { "Content-Type": "application/json" }, body: body === undefined ? null : isForm ? body : JSON.stringify(body) });
  } catch (problem) {
    if (signal?.aborted) throw problem;
    throw new Problem(0, "The server can't be reached. Check your connection.");
  }
  if (!response.ok) {
    const answer = await response.json().catch(() => null) as { detail?: string } | null;
    throw new Problem(response.status, answer?.detail ?? (response.status === 401 ? "Please sign in again." : "That did not work. Try it again."));
  }
  const text = await response.text();
  return (text ? JSON.parse(text) : undefined) as T;
}

export type Type = "TEXT" | "NUMBER" | "DATE" | "TIME" | "YES_NO";
export type Column = { name: string; label: string; type: Type; keep: boolean; made?: boolean | null };
export type StepKind = "BLANK" | "TRIM" | "CASE" | "SWAP" | "REPLACE" | "FILL" | "ROUND" | "MATH" | "PART" | "KEEP" | "DEDUPE" | "MASK";
export type Step = { kind: StepKind; column: string | null; find: string | null; value: string | null; other?: string | null };
export type RuleKind = "REQUIRED" | "RANGE" | "ONE_OF" | "UNIQUE";
export type Rule = { kind: RuleKind; column: string; min: number | null; max: number | null; values: string[] | null };
export type Recipe = { columns: Column[]; steps: Step[]; rules: Rule[] };
export type Personal = "EMAIL" | "PHONE" | "IBAN" | "CARD" | "IP" | "NAME" | "ADDRESS" | "BIRTHDAY" | "NATIONAL_ID";
export type FindingKind = "NOTHING" | "SPACES" | "DUPLICATES" | "EMPTY_COLUMN" | "CAPITALS" | "SIMILAR" | "WRONG" | "MIXED" | "UNCLEAR" | "GAPS" | "KEY" | "FAR" | "CONSTANT" | Personal;
export type Finding = { kind: FindingKind; level: "PROBLEM" | "PERSONAL" | "HINT"; column: string | null; count: number; examples: string[]; step: Step | null; rule: Rule | null; hide: boolean; suggested: boolean };
export type Score = { score: number; complete: number; correct: number; unique: number; even: number };
export type ColumnProfile = { name: string; type: Type; filled: number; different: number; isMore: boolean; top: { text: string; count: number }[]; least: string | null; most: string | null; average: number | null; middle: number | null; bars: { from: string; to: string; count: number }[]; wrong: number; wrongExamples: string[]; personal: Personal | null };
export type FileProfile = { rows: number; columns: ColumnProfile[]; findings: Finding[]; score: Score };
export type Field = { key: string; label: string; type: Type };
export type Measure = "COUNT" | "SUM" | "AVERAGE" | "LEAST" | "MOST";
export type Chart = { by: string; measure: Measure; of: string | null };
export type ChartData = { kind: "VALUES" | "RANGES" | "DAY" | "MONTH" | "YEAR"; points: { label: string; value: number | null; rows: number; filter: string | null }[]; groups: number };
export type Status = "NEW" | "QUEUED" | "RUNNING" | "DONE" | "FAILED";
export type SourceKind = "FILE" | "PASTE" | "SAMPLE" | "ADDRESS" | "API" | "DATABASE" | "JOIN";
export type Origin = { kind: SourceKind; file?: string; address?: string; header?: string; pageBy?: string; host?: string; port?: number; database?: string; username?: string; table?: string; leftKey?: string; rightKey?: string; keepAll?: boolean };
export type Item = {
  id: string; name: string; kind: SourceKind; format: string; everyHours: number | null; rows: number; columns: number; loadedAt: string | null; status: Status; problem: string | null; scoreBefore: number | null; scoreAfter: number | null;
  description: string; tags: string[]; columnNames: string[]; personal: number; isShared: boolean; madeFrom: string[];
};
export type FileInfo = { format: string; part: string | null; parts: { name: string; rows: number }[]; fetchedAt: string; size: number };
export type Known = { name: string; type: Type; personal: Personal | null };
export type Link = { id: string; name: string };
export type Detail = {
  id: string; name: string; origin: Origin; canLoadAgain: boolean; file: FileInfo; everyHours: number | null; nextRunAt: string | null; recipe: Recipe; fields: Field[] | null; rows: number; loadedAt: string | null; chart: Chart | null; shareCode: string | null;
  description: string; tags: string[]; notes: Record<string, string>; known: Known[] | null; leastScore: number | null; madeFrom: Link[]; usedBy: Link[];
};
export type Change = { kind: "ADDED" | "REMOVED" | "RENAMED" | "TYPE"; column: string; to: string | null; was: Type | null; is: Type | null };
export type ChangeSet = { changes: Change[]; at: string };
export type EventKind = "CREATED" | "RECIPE" | "SETTINGS" | "NEW_FILE" | "COLUMNS" | "SHARED" | "UNSHARED" | "EXPORTED" | "DELETED" | "STOPPED";
export type Event = { datasetId: string | null; datasetName: string; kind: EventKind; detail: string; at: string };
export type Cell = string | number | boolean | null;
export type Preview = { read: number; loaded: number; removed: number; rejected: number; steps: number[]; rules: number[]; wrongTypes: number; rows: { line: number; state: "LOADED" | "REMOVED" | "REJECTED"; reason: string | null; before: string[]; after: string[] | null }[] };
export type Profile = { label: string; type: Type; filled: number; different: number; least: string | null; most: string | null };
export type Run = {
  id: string; status: Status; startedBy: "FIRST" | "PERSON" | "SCHEDULE" | "CHAIN"; read: number; loaded: number; removed: number; rejected: number; scoreBefore: number | null; scoreAfter: number | null; problem: string | null; createdAt: string; startedAt: string | null; endedAt: string | null;
  report: { steps: { step: Step; count: number }[]; rules: { rule: Rule; count: number }[]; wrongTypes: number; profile: Profile[]; before: Score | null; after: Score | null } | null;
};
export type User = { id: string; name: string; email: string; isDemo: boolean };

export const useMe = () => useQuery({ queryKey: ["me"], queryFn: async () => (await call<{ user: User | null }>("GET", "/account/me")).user, staleTime: 60_000 });
export const isActive = (status: Status) => status === "QUEUED" || status === "RUNNING";
