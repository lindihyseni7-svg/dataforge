import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { Link, useNavigate } from "react-router";
import { call, useMe, type User } from "../api";
import { Footer, Logo, useTitle, Wrong } from "../ui";

type Mark = string | [was: string, is: string];
const proof: { cells: Mark[]; note?: string; out?: boolean }[] = [
  { cells: ["10041", ["3/2/2026", "2026-02-03"], "Drita Berisha", ["PRIZREN", "Prizren"], ["€1,071.00", "1071.00"]] },
  { cells: ["10042", "2026-02-04", ["Ilir  Bytyqi", "Ilir Bytyqi"], ["Pristina", "Prishtina"], "62.90"] },
  { cells: ["10042", "2026-02-04", "Ilir Bytyqi", "Prishtina", "62.90"], note: "there already, taken out", out: true },
  { cells: ["10043", ["04.02.2026", "2026-02-04"], "Nora Osmani", [" peja ", "Peja"], ["349,00 €", "349.00"]] },
  { cells: ["10044", "31/02/2026", "Arta Krasniqi", "Gjilan", "24.50"], note: "no such day, set aside", out: true },
  { cells: ["10045", "2026-02-06", "Fatos Hoxha", ["ferizaj", "Ferizaj"], ["1.240,80", "1240.80"]] },
];

function ProofSheet() {
  const [isClean, setIsClean] = useState(false);
  return (
    <figure className="proof">
      <figcaption><span>orders.csv, an example</span><span className="switch"><button type="button" aria-pressed={!isClean} onClick={() => setIsClean(false)}>Corrections</button><button type="button" aria-pressed={isClean} onClick={() => setIsClean(true)}>Result</button></span></figcaption>
      <div className="scroll" tabIndex={0} role="region" aria-label="Example of a corrected file">
        <table className={isClean ? "data" : "data marked"}>
          <thead><tr>{["Order", "Date", "Customer", "City", "Total"].map((name) => <th key={name} scope="col" className={name === "Total" ? "is-number" : undefined}>{name}</th>)}</tr></thead>
          <tbody>{proof.filter(({ out }) => !isClean || !out).map(({ cells, note, out }, row) => (
            <tr key={row} className={out ? "out" : undefined}>{cells.map((mark, index) => (
              <td key={index} className={index === 4 ? "is-number" : undefined}>
                {typeof mark === "string" ? mark : isClean ? mark[1] : <><del>{mark[0]}</del> <ins>{mark[1]}</ins></>}
                {note && index === 4 && <><br /><em>{note}</em></>}
              </td>
            ))}</tr>
          ))}</tbody>
        </table>
      </div>
    </figure>
  );
}

export function Landing() {
  useTitle("");
  const me = useMe();
  const client = useQueryClient();
  const navigate = useNavigate();
  const demo = useMutation({ mutationFn: () => call<{ user: User }>("POST", "/account/demo"), onSuccess: ({ user }) => { client.clear(); client.setQueryData(["me"], user); void navigate("/desk"); } });
  const start = me.data
    ? <Link to="/desk" className="button">Open your datasets</Link>
    : <><button type="button" disabled={demo.isPending} onClick={() => demo.mutate()}>{demo.isPending ? "Preparing the files…" : "Try it with a messy file"}</button><Link to="/register" className="plain">Create an account</Link></>;
  return (
    <div className="landing">
      <header className="masthead"><Logo /><p>Clean tables from messy files</p>{me.data ? <Link to="/desk">Datasets</Link> : <Link to="/login">Sign in</Link>}</header>
      <main>
        <section className="lead">
          <div>
            <h1>Every file has mistakes. See each one corrected.</h1>
            <p>DataForge reads a CSV file, repairs dates, prices and names, sets aside what makes no sense, and gives you a table that you can trust.</p>
            <p className="row">{start}</p>
            <Wrong problem={demo.error} />
            {!me.data && <small>No email needed. The guest account disappears after a day.</small>}
          </div>
          <ProofSheet />
        </section>
        <section className="three" aria-label="How it works">
          <article><h2>Read</h2><p>Drop a file, or give an address that DataForge visits every day. It finds the separator, the letters and the type of each column by itself.</p></article>
          <article><h2>Correct</h2><p>Build the recipe from small steps. The proof sheet shows at once what each step changes, before anything is saved.</p></article>
          <article><h2>Publish</h2><p>Sort it, draw it, download it, or share one link. If tomorrow’s file is broken, the last good table stays.</p></article>
        </section>
        <section className="closing">
          <h2>Nothing disappears in silence</h2>
          <p>A row that breaks a rule isn’t deleted. It waits in a list with its line number and the reason, such as <q>Pieces: 1500 is more than 100</q>, so you can repair the source.</p>
        </section>
      </main>
      <Footer />
    </div>
  );
}
