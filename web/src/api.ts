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
export type Column = { name: string; label: string; type: Type; keep: boolean };
export type StepKind = "TRIM" | "CASE" | "REPLACE" | "FILL" | "KEEP" | "DEDUPE";
export type Step = { kind: StepKind; column: string | null; find: string | null; value: string | null };
export type RuleKind = "REQUIRED" | "RANGE" | "ONE_OF" | "UNIQUE";
export type Rule = { kind: RuleKind; column: string; min: number | null; max: number | null; values: string[] | null };
export type Recipe = { columns: Column[]; steps: Step[]; rules: Rule[] };
export type Field = { key: string; label: string; type: Type };
export type Measure = "COUNT" | "SUM" | "AVERAGE" | "LEAST" | "MOST";
export type Chart = { by: string; measure: Measure; of: string | null };
export type ChartData = { kind: "VALUES" | "RANGES" | "DAY" | "MONTH" | "YEAR"; points: { label: string; value: number | null; rows: number; filter: string | null }[]; groups: number };
export type Status = "NEW" | "QUEUED" | "RUNNING" | "DONE" | "FAILED";
export type Item = { id: string; name: string; fromAddress: boolean; everyHours: number | null; rows: number; columns: number; loadedAt: string | null; status: Status; problem: string | null };
export type Detail = { id: string; name: string; sourceUrl: string | null; everyHours: number | null; nextRunAt: string | null; recipe: Recipe; fields: Field[] | null; rows: number; loadedAt: string | null; chart: Chart | null; shareCode: string | null };
export type Cell = string | number | boolean | null;
export type Preview = { read: number; loaded: number; removed: number; rejected: number; steps: number[]; rules: number[]; wrongTypes: number; rows: { line: number; state: "LOADED" | "REMOVED" | "REJECTED"; reason: string | null; before: string[]; after: string[] | null }[] };
export type Profile = { label: string; type: Type; filled: number; different: number; least: string | null; most: string | null };
export type Run = {
  id: string; status: Status; startedBy: "FIRST" | "PERSON" | "SCHEDULE"; read: number; loaded: number; removed: number; rejected: number; problem: string | null; createdAt: string; startedAt: string | null; endedAt: string | null;
  report: { steps: { step: Step; count: number }[]; rules: { rule: Rule; count: number }[]; wrongTypes: number; profile: Profile[] } | null;
};
export type User = { id: string; name: string; email: string; isDemo: boolean };

export const useMe = () => useQuery({ queryKey: ["me"], queryFn: async () => (await call<{ user: User | null }>("GET", "/account/me")).user, staleTime: 60_000 });
export const isActive = (status: Status) => status === "QUEUED" || status === "RUNNING";
