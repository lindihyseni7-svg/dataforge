import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Hammer } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { Link, useNavigate } from "react-router";
import { call, useMe, type Recipe, type SourceKind, type User } from "../api";
import { Canvas, sourceIcons } from "../canvas";
import anvil from "../images/anvil.webp";
import sparks from "../images/sparks.webp";
import { Footer, Logo, Temper, useTitle, Wrong } from "../ui";
import { nodesOf } from "./pipeline";

const names = ["Order", "Date", "Customer", "City", "Total"];
/** Rows like those in the example file: what was written, and what it becomes. */
const bars: [string, string][][] = [
  [["10061 ", "10061"], ["17/02/2026", "2026-02-17"], ["genta  SHALA", "Genta Shala"], ["Pristina", "Prishtina"], ["78,40 €", "78.40"]],
  [["№ 10142", "10142"], ["3.4.2026", "2026-04-03"], [" ILIR bytyqi", "Ilir Bytyqi"], ["PRIZREN", "Prizren"], ["€1.240,80", "1240.80"]],
  [["10343", "10343"], ["10 Sep 2026", "2026-09-10"], ["Nora Osmani.", "Nora Osmani"], [" peja ", "Peja"], ["n/a", ""]],
];

/** The picture and the row belong together: each strike throws sparks from the hot iron and corrects one value. */
function Forge() {
  const paper = useRef<HTMLCanvasElement>(null);
  const [{ bar, done }, setState] = useState({ bar: 0, done: 0 });
  const [hit, setHit] = useState(0);
  const cells = bars[bar]!, isDone = done === cells.length;
  const strike = () => { setHit((count) => count + 1); setState((now) => now.done === bars[now.bar]!.length ? { bar: (now.bar + 1) % bars.length, done: 1 } : { ...now, done: now.done + 1 }); };

  // The first row is worked by itself, and then it waits for the visitor.
  const hasStarted = useRef(false);
  useEffect(() => {
    if (hasStarted.current || done >= bars[0]!.length || bar !== 0) return;
    const timer = setTimeout(strike, done === 0 ? 1100 : 780);
    return () => clearTimeout(timer);
  }, [bar, done]);

  useEffect(() => {
    if (hit === 0 || matchMedia("(prefers-reduced-motion: reduce)").matches) return;
    const canvas = paper.current!, box = canvas.getBoundingClientRect(), pen = canvas.getContext("2d")!;
    const scale = Math.min(2, devicePixelRatio);
    canvas.width = box.width * scale; canvas.height = box.height * scale;
    pen.scale(scale, scale); pen.lineCap = "round";
    // The hot end of the iron in the picture, which is cut like "object-fit: cover".
    const wide = Math.max(box.width / 1024, box.height / 682), x = box.width * 0.5 + (0.533 - 0.5) * 1024 * wide, y = box.height * 0.5 + (0.49 - 0.5) * 682 * wide;
    const all = Array.from({ length: 70 }, () => { const way = Math.PI * (1.02 + Math.random() * 0.96), speed = 2.5 + Math.random() * 9; return { x, y, dx: Math.cos(way) * speed, dy: Math.sin(way) * speed * 0.75, life: 1, less: 0.014 + Math.random() * 0.03, thick: 0.7 + Math.random() * 1.7 }; });
    let frame = 0;
    const draw = () => {
      pen.clearRect(0, 0, box.width, box.height);
      let left = false;
      for (const one of all) {
        if (one.life <= 0) continue;
        left = true;
        const fromX = one.x, fromY = one.y;
        one.x += one.dx; one.y += one.dy; one.dy += 0.24; one.dx *= 0.985; one.life -= one.less;
        pen.strokeStyle = `rgb(255 ${Math.round(110 + one.life * 130)} ${Math.round(40 + one.life * 120)} / ${Math.max(0, one.life)})`;
        pen.lineWidth = one.thick; pen.beginPath(); pen.moveTo(fromX, fromY); pen.lineTo(one.x + one.dx, one.y + one.dy); pen.stroke();
      }
      if (left) frame = requestAnimationFrame(draw);
    };
    draw();
    return () => cancelAnimationFrame(frame);
  }, [hit]);

  return (
    <>
      <div className="forge-photo"><img src={anvil} alt="A smith shapes a piece of glowing iron on an anvil" width={1024} height={682} fetchPriority="high" />{hit > 0 && <i key={hit} className="flash" />}<canvas ref={paper} aria-hidden="true" /></div>
      <div className={`ingot${isDone ? " cool" : ""}`}>
        <dl>{cells.map(([was, is], index) => <div key={`${bar} ${index}`} className={index < done ? "clean" : undefined}><dt>{names[index]}</dt><dd key={index < done ? "is" : "was"}>{index < done ? is || "empty" : was}</dd></div>)}</dl>
        <button type="button" onClick={() => { hasStarted.current = true; strike(); }}><Hammer aria-hidden="true" size={18} />{isDone ? "Next row" : "Strike"}</button>
      </div>
    </>
  );
}

/** What the example of the demo does, with its real numbers. */
const example: Recipe = {
  columns: ["Order No", "Date", "Customer", "City", "Product", "Pieces", "Total", "Paid"].map((name) => ({ name, label: name, type: "TEXT", keep: true })),
  steps: [{ kind: "BLANK", column: null, find: null, value: null }, { kind: "TRIM", column: null, find: null, value: null }, { kind: "SWAP", column: "City", find: "Pristina", value: "Prishtina" }, { kind: "CASE", column: "City", find: null, value: "TITLE" }, { kind: "DEDUPE", column: null, find: null, value: null }],
  rules: [{ kind: "UNIQUE", column: "Order No", min: null, max: null, values: null }, { kind: "REQUIRED", column: "Customer", min: null, max: null, values: null }, { kind: "RANGE", column: "Pieces", min: 1, max: 100, values: null }],
};
const tally = { read: 485, loaded: 471, removed: 5, rejected: 9, steps: [1, 53, 3, 54, 5] };

const ways: [SourceKind, string, string][] = [
  ["FILE", "Files", "Excel with its sheets, CSV, JSON, XML, a saved web page, also packed as ZIP or GZIP"], ["PASTE", "Pasted cells", "Copy them from Excel or from a page, and paste"], ["ADDRESS", "Web addresses", "A file, a table on a page, a Google Sheet, a file on GitHub"],
  ["API", "APIs", "JSON lists in pages, with a token or a key"], ["DATABASE", "PostgreSQL", "One table or view, over a connection that can only read"], ["JOIN", "Your own datasets", "Put two of them together. New data in one makes the result again"],
];

export function Landing() {
  useTitle("");
  const me = useMe();
  const client = useQueryClient();
  const navigate = useNavigate();
  const demo = useMutation({ mutationFn: () => call<{ user: User }>("POST", "/account/demo"), onSuccess: ({ user }) => { client.clear(); client.setQueryData(["me"], user); void navigate("/desk"); } });
  const begin = me.data ? <Link to="/desk" className="button">Open your catalog</Link>
    : <><button type="button" disabled={demo.isPending} onClick={() => demo.mutate()}>{demo.isPending ? "Preparing the data…" : "Try it with messy data"}</button><Link to="/register" className="plain">Create an account</Link></>;
  return (
    <div className="landing">
      <section className="hero">
        <header><Logo />{me.data ? <Link to="/desk">Catalog</Link> : <Link to="/login">Sign in</Link>}</header>
        <div className="hero-text"><h1>Messy data goes in hot. A clean table comes out.</h1>
          <p>DataForge finds the mistakes in your files, APIs and databases, suggests how to repair them, and shows every change before it happens.</p>
          <p className="row">{begin}</p><Wrong problem={demo.error} />{!me.data && <small>No email needed. The guest account disappears after a day.</small>}</div>
        <Forge />
      </section>
      <main>
        <section className="ways"><h2>Bring it as it is</h2><ul>{ways.map(([kind, name, text]) => { const Icon = sourceIcons[kind]; return <li key={kind}><Icon aria-hidden="true" size={26} strokeWidth={1.6} /><div><h3>{name}</h3><p>{text}</p></div></li>; })}</ul></section>
        <section className="belt"><div className="belt-text"><h2>See every row on its way</h2><p>This is the pipeline of the example in the demo. Move a step, add one in between, and the numbers and the table follow at once.</p></div>
          <Canvas nodes={nodesOf(example, { icon: sourceIcons.FILE, title: "File", detail: "shop-orders.csv" }, tally, true)} /></section>
        <section className="mark"><div><h2>A mark that you can check</h2><p>Four shares make a score from 0 to 100. The same file always gets the same score, and you can stop a run when a file is too bad. The last good table stays.</p></div>
          <figure><Temper before={95} after={99} size="big" /><figcaption>The orders of the demo: the file and the table</figcaption>
            <dl><div><dt>Complete</dt><dd>30</dd></div><div><dt>Correct</dt><dd>30</dd></div><div><dt>Unique</dt><dd>20</dd></div><div><dt>Even</dt><dd>20</dd></div></dl></figure></section>
        <section className="aside" style={{ backgroundImage: `linear-gradient(90deg, #0f1315 20%, #0f1315d0 55%, #0f131555), url(${sparks})` }}><h2>Nothing disappears in silence</h2>
          <p>A row that breaks a rule waits in a list with its line and the reason: <q>Pieces: 1500 is more than 100</q>. A column that is new, gone or renamed is noticed. Emails, phones and bank accounts are found, and you can hide them.</p>
          <p className="row">{begin}</p></section>
      </main>
      <Footer />
    </div>
  );
}
