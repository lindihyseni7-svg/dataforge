import { Link } from "react-router";
import { Logo, useTitle } from "../ui";

export function Missing() {
  useTitle("Not found");
  return <main className="narrow"><Logo /><h1>This page is not here</h1><p>The address is wrong, or the page is not shared any more.</p><p><Link to="/">Go to the start</Link></p></main>;
}
