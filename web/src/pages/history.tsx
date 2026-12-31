import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";
import { call, type Event } from "../api";
import { Empty, Loading, useTitle, Wrong } from "../ui";
import { events, formatName, when } from "../words";
import { useDatasets } from "./desk";

export function EventList({ dataset }: { dataset?: string }) {
  const list = useQuery({ queryKey: ["events", dataset], queryFn: () => call<Event[]>("GET", `/events${dataset ? `?dataset=${dataset}` : ""}`), staleTime: 0 });
  const here = new Set(useDatasets().data?.map(({ id }) => id));
  if (list.isPending) return <Loading />;
  if (list.error) return <Wrong problem={list.error} />;
  if (list.data?.length === 0) return <Empty title="Nothing happened yet"><p>Every change to a dataset is written down here.</p></Empty>;
  return <ol className="events">{list.data?.map(({ datasetId, datasetName, kind, detail, at }, index) => (
    <li key={index}><time dateTime={at}>{when(at)}</time><span><strong>{events[kind]}</strong>{detail && <small>{kind === "CREATED" ? detail === "Joined" ? "From two datasets" : `From ${formatName(detail)}` : detail}</small>}</span>{!dataset && (datasetId && here.has(datasetId) ? <Link to={`/desk/${datasetId}`}>{datasetName}</Link> : <span className="quiet">{datasetName}</span>)}</li>
  ))}</ol>;
}

export function HistoryPage() {
  useTitle("History");
  return <><div className="head"><div><h1>History</h1><p>The last 100 changes in your account. Nobody can edit this list.</p></div></div><EventList /></>;
}
