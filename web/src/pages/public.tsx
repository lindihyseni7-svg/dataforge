import { useQuery } from "@tanstack/react-query";
import { useParams } from "react-router";
import { call, type Chart, type Field } from "../api";
import { DataView } from "../data-table";
import { Footer, Loading, Logo, useTitle } from "../ui";
import { when } from "../words";
import { Missing } from "./missing";

type Page = { name: string; description: string; notes: Record<string, string>; sourceUrl: string | null; fields: Field[]; rows: number; loadedAt: string; chart: Chart | null };

export function PublicPage() {
  const { code } = useParams();
  const page = useQuery({ queryKey: ["public", code], queryFn: () => call<Page>("GET", `/public/${code}`) });
  useTitle(page.data?.name ?? "Table");
  if (page.isPending) return <main className="page"><Loading /></main>;
  if (!page.data) return <Missing />;
  const { name, description, notes, sourceUrl, fields, loadedAt, chart } = page.data;
  return (
    <>
      <header className="bar"><Logo /></header>
      <main className="page">
        <h1>{name}</h1>
        <p className="quiet">Loaded {when(loadedAt)}{sourceUrl && <> from <a href={sourceUrl} rel="noreferrer nofollow">{new URL(sourceUrl).hostname}</a></>}. Published by a person who uses DataForge.</p>
        {description && <p className="about">{description}</p>}
        <DataView path={`/public/${code}`} version={loadedAt} fields={fields} chart={chart} />
        {Object.keys(notes).length > 0 && <section><h2>What the columns mean</h2><dl className="meanings">{Object.entries(notes).map(([column, text]) => <div key={column}><dt>{column}</dt><dd>{text}</dd></div>)}</dl></section>}
      </main>
      <Footer />
    </>
  );
}
