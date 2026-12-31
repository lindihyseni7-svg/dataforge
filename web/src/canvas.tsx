import { Baseline, Braces, Calculator, CaseSensitive, ClipboardPaste, Combine, Copy, Database, Eraser, EyeOff, FileSpreadsheet, Filter, FlaskConical, GripVertical, Link as LinkIcon, PaintBucket, PenLine, Plus, Replace, Scissors, ShieldCheck, Space, Table2, type LucideIcon } from "lucide-react";
import { useEffect, useLayoutEffect, useRef, useState } from "react";
import type { SourceKind, StepKind } from "./api";
import { number } from "./words";

export const stepIcons: Record<StepKind, LucideIcon> = { BLANK: Eraser, TRIM: Space, CASE: CaseSensitive, SWAP: PenLine, REPLACE: Replace, FILL: PaintBucket, ROUND: Baseline, MATH: Calculator, PART: Scissors, KEEP: Filter, DEDUPE: Copy, MASK: EyeOff };
export const sourceIcons: Record<SourceKind, LucideIcon> = { FILE: FileSpreadsheet, PASTE: ClipboardPaste, SAMPLE: FlaskConical, ADDRESS: LinkIcon, API: Braces, DATABASE: Database, JOIN: Combine };
export const rulesIcon = ShieldCheck, tableIcon = Table2;

export type Node = { id: string; icon: LucideIcon; title: string; detail: string; result?: string | undefined; lost?: string | undefined; /** Rows that go on from here. */ rows?: number | undefined; /** Its place between the steps, if it is one. */ step?: number };

const HIGH = 96, ROW = 158, EDGE = 26;

/** The colors of steel while it cools down, from the source to the table. */
const heat = [[255, 98, 36], [240, 172, 66], [160, 104, 182], [82, 148, 214]];
function color(part: number) {
  const at = Math.min(0.9999, Math.max(0, part)) * (heat.length - 1), from = heat[Math.floor(at)]!, to = heat[Math.floor(at) + 1]!;
  return `rgb(${from.map((value, index) => Math.round(value + (to[index]! - value) * (at % 1))).join(" ")})`;
}

/** Nodes in rows, like words in a text. The lines are drawn between them, also from the end of a row to the next one. */
export function Canvas({ nodes, chosen, isBusy = false, onChoose, onInsert, onMove }: { nodes: Node[]; chosen?: string | undefined; isBusy?: boolean; onChoose?: (id: string) => void; onInsert?: (at: number) => void; onMove?: (from: number, to: number) => void }) {
  const area = useRef<HTMLDivElement>(null);
  const [width, setWidth] = useState(0);
  const [drag, setDrag] = useState<{ id: string; from: number; to: number; x: number; y: number; startX: number; startY: number } | null>(null);
  useLayoutEffect(() => setWidth(area.current!.clientWidth), []);
  useEffect(() => { const watch = new ResizeObserver(([entry]) => setWidth(Math.round(entry!.contentRect.width))); watch.observe(area.current!); return () => watch.disconnect(); }, []);

  const inside = Math.max(0, width - EDGE * 2);
  const perRow = Math.max(1, Math.floor((inside + 54) / (176 + 54)));
  const wide = perRow === 1 ? inside : Math.min(212, (inside - (perRow - 1) * 54) / perRow);
  const gap = perRow === 1 ? 0 : Math.min(84, (inside - perRow * wide) / (perRow - 1));
  const high = perRow === 1 ? HIGH + 52 : ROW;
  const place = (index: number) => ({ x: EDGE + (index % perRow) * (wide + gap), y: 22 + Math.floor(index / perRow) * high });
  const steps = nodes.filter(({ step }) => step !== undefined);
  const first = nodes.findIndex(({ step }) => step !== undefined);
  // While somebody drags, the others make room.
  const order = drag ? (() => { const list = nodes.toSpliced(first + drag.from, 1); return list.toSpliced(first + drag.to, 0, nodes[first + drag.from]!); })() : nodes;
  const last = nodes.length - 1;

  const move = (event: React.PointerEvent) => {
    if (!drag) return;
    const box = area.current!.getBoundingClientRect();
    const x = event.clientX - box.left - drag.startX, y = event.clientY - box.top - drag.startY;
    let best = drag.to, least = Infinity;
    for (let index = 0; index < steps.length; index++) {
      const spot = place(first + index), distance = Math.hypot(spot.x - x, spot.y - y);
      if (distance < least) { least = distance; best = index; }
    }
    setDrag({ ...drag, x, y, to: best });
  };

  return (
    <div ref={area} className={`canvas${isBusy ? " busy" : ""}${perRow === 1 ? " upright" : ""}`} style={{ height: 22 + Math.ceil(nodes.length / perRow) * high + (perRow === 1 ? -14 : 4) }}>
      {width > 0 && <>
        <svg aria-hidden="true" width={width} height="100%">
          {order.slice(0, -1).map((node, index) => {
            const from = place(index), to = place(index + 1), middle = from.y + HIGH / 2;
            const path = perRow === 1 ? `M${from.x + 30} ${from.y + HIGH} V${to.y}`
              : from.y === to.y ? `M${from.x + wide} ${middle} H${to.x}`
              : `M${from.x + wide} ${middle} h4 q10 0 10 10 V${to.y - 24} q0 10 -10 10 H${to.x - 4} q-10 0 -10 10 V${to.y + HIGH / 2 - 10} q0 10 10 10 h4`;
            return <g key={node.id} style={{ stroke: color((index + 0.5) / last) }}><path d={path} /><path d={path} className="spark" /></g>;
          })}
        </svg>
        <ol>{order.map((node, index) => {
          const spot = place(index), isDragged = drag?.id === node.id, Icon = node.icon;
          return (
            <li key={node.id} className={`node${chosen === node.id ? " chosen" : ""}${isDragged ? " dragged" : ""}`} style={{ width: wide, height: HIGH, transform: `translate(${isDragged ? drag.x : spot.x}px, ${isDragged ? drag.y : spot.y}px)`, "--heat": color(index / last) } as React.CSSProperties}>
              {onChoose ? <button type="button" aria-pressed={chosen === node.id} onClick={() => onChoose(node.id)}><Body node={node} Icon={Icon} /></button> : <div className="node-in"><Body node={node} Icon={Icon} /></div>}
              {node.step !== undefined && onMove && steps.length > 1 && <span className="grip" aria-hidden="true"
                onPointerDown={(event) => { event.preventDefault(); event.currentTarget.setPointerCapture(event.pointerId); const box = area.current!.getBoundingClientRect(); setDrag({ id: node.id, from: node.step!, to: node.step!, x: spot.x, y: spot.y, startX: event.clientX - box.left - spot.x, startY: event.clientY - box.top - spot.y }); }}
                onPointerMove={move} onPointerCancel={() => setDrag(null)} onPointerUp={() => { if (drag && drag.from !== drag.to) onMove(drag.from, drag.to); setDrag(null); }}><GripVertical size={18} /></span>}
              {node.lost && <span className="lost">{node.lost}</span>}
            </li>
          );
        })}</ol>
        {order.slice(0, -1).map((node, index) => {
          const from = place(index), to = place(index + 1);
          const at = perRow === 1 ? { left: from.x + 30, top: from.y + HIGH + 26 } : from.y === to.y ? { left: from.x + wide + gap / 2, top: from.y + HIGH / 2 } : { left: width / 2, top: to.y - 14 };
          const canInsert = onInsert && index <= steps.length + first - 1;
          return <div key={node.id} className={`joint${perRow === 1 || from.y !== to.y ? " side" : ""}`} style={at}>
            {canInsert && <button type="button" aria-label={index === 0 ? "Add a step at the start" : `Add a step after ${node.title}`} onClick={() => onInsert(index - first + 1)}><Plus aria-hidden="true" size={16} /></button>}
            {node.rows !== undefined && <span>{number(node.rows)}<span className="hidden"> rows go on</span></span>}
          </div>;
        })}
      </>}
    </div>
  );
}

const Body = ({ node, Icon }: { node: Node; Icon: LucideIcon }) => <><span className="node-name"><Icon aria-hidden="true" size={18} /><strong>{node.title}</strong></span><span className="node-detail">{node.detail}</span>{node.result && <span className="node-result">{node.result}</span>}</>;
