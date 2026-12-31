import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ArrowRight } from "lucide-react";
import { useState } from "react";
import { useNavigate } from "react-router";
import { call, type ColumnProfile, type Detail, type FileProfile, type Finding, type Recipe } from "../api";
import { isSolved, toggle } from "../recipe-tools";
import { Loading, ScoreParts, Select, Temper, Wrong } from "../ui";
import { count, findingText, number, types } from "../words";

export function Check({ dataset, onSaved }: { dataset: Detail; onSaved: () => Promise<unknown> }) {
  const path = `/datasets/${dataset.id}`;
  const client = useQueryClient();
  const profile = useQuery({ queryKey: ["profile", dataset.id, dataset.file.fetchedAt, dataset.file.part], queryFn: () => call<FileProfile>("GET", `${path}/profile`), staleTime: Infinity });
  const part = useMutation({ mutationFn: (name: string) => call("PUT", `${path}/part`, { part: name }), onSuccess: async () => { client.removeQueries({ queryKey: ["profile", dataset.id] }); await onSaved(); } });
  return (
    <>
      {dataset.file.parts.length > 1 && <div className="which"><Select label="This source has more than one table. Read" value={dataset.file.part ?? ""} disabled={part.isPending || dataset.loadedAt !== null} options={dataset.file.parts.map(({ name, rows }) => [name, rows < 0 ? name : `${name} (${count(rows, "row")})`])} onPick={(name) => part.mutate(name)} />{dataset.loadedAt && <p className="quiet">To read another one, add the source again as a new dataset.</p>}<Wrong problem={part.error} /></div>}
      <Wrong problem={profile.error} />
      {profile.isPending || part.isPending ? <Loading rows={7} /> : profile.data && <Report key={dataset.file.fetchedAt} dataset={dataset} profile={profile.data} onSaved={onSaved} />}
    </>
  );
}

const groups: [Finding["level"], string, string][] = [["PROBLEM", "Problems", "Mistakes that can be corrected or set aside."], ["PERSONAL", "About people", "Everybody who gets the table can read these, unless you hide them."], ["HINT", "Worth a look", "Perhaps they are right. You know it better."]];

function Report({ dataset, profile, onSaved }: { dataset: Detail; profile: FileProfile; onSaved: () => Promise<unknown> }) {
  const [recipe, setRecipe] = useState<Recipe>(dataset.recipe);
  const navigate = useNavigate();
  const isChanged = JSON.stringify(recipe) !== JSON.stringify(dataset.recipe);
  const save = useMutation({ mutationFn: async () => { if (isChanged) { await call("PUT", `/datasets/${dataset.id}/draft`, recipe); await onSaved(); } }, onSuccess: () => navigate(`/desk/${dataset.id}/pipeline`) });
  const { findings, columns, rows, score } = profile;
  const solvable = findings.filter(({ step, rule, hide }) => step ?? rule ?? hide);
  const solved = solvable.filter((finding) => isSolved(finding, recipe)).length;
  return (
    <div className="check">
      <section className="verdict" aria-label="Quality of the file">
        <div><p>The file as it came, {count(rows, "row")}</p><Temper before={score.score} size="big" /></div>
        <ScoreParts score={score} />
      </section>
      {groups.map(([level, title, text]) => {
        const all = findings.filter((finding) => finding.level === level);
        return all.length > 0 && <section key={level} className="findings" aria-label={title}><h2>{title}</h2><p className="quiet">{text}</p>
          <ul>{all.map((finding) => {
            const words = findingText(finding), canSolve = Boolean(finding.step ?? finding.rule ?? finding.hide);
            return <li key={`${finding.kind} ${finding.column} ${finding.examples[0]}`}>
              {canSolve ? <label><input type="checkbox" role="switch" checked={isSolved(finding, recipe)} onChange={() => setRecipe(toggle(finding, recipe))} /><span><strong>{words.title}</strong><small>{words.fix}</small></span></label>
                : <div><span><strong>{words.title}</strong><small>{words.fix}</small></span></div>}</li>;
          })}</ul></section>;
      })}
      {findings.length === 0 && <p>Nothing is wrong with this file.</p>}
      <section aria-labelledby="columns-title"><h2 id="columns-title">{count(columns.length, "column")}</h2><ul className="profiles">{columns.map((column) => <Profile key={column.name} column={column} rows={rows} />)}</ul></section>
      <div className="next"><p>{solvable.length > 0 ? `${solved} of ${count(solvable.length, "suggestion")} chosen` : "Nothing to choose"}</p><Wrong problem={save.error} /><button type="button" disabled={save.isPending} onClick={() => save.mutate()}>Go to the pipeline<ArrowRight aria-hidden="true" size={18} /></button></div>
    </div>
  );
}

function Profile({ column: { name, type, filled, different, isMore, top, least, most, average, middle, bars, wrong, personal }, rows }: { column: ColumnProfile; rows: number }) {
  const highest = Math.max(...(bars.length > 0 ? bars : top).map((one) => one.count), 1);
  const share = rows === 0 ? 0 : Math.floor((filled / rows) * 1000) / 10;
  return (
    <li className="profile">
      <h3>{name}</h3>
      <p className="profile-type">{types[type]}{personal && ", about people"}</p>
      {bars.length > 0
        ? <figure><div className="histogram" role="img" aria-label={`From ${least} to ${most}. Most rows are between ${bars.find((bar) => bar.count === highest)?.from} and ${bars.find((bar) => bar.count === highest)?.to}.`}>{bars.map((bar) => <i key={bar.from} title={`${bar.from} to ${bar.to}: ${count(bar.count, "row")}`}><b style={{ height: `${bar.count === 0 ? 0 : Math.max(3, (bar.count / highest) * 100)}%` }} /></i>)}</div><figcaption><span>{least}</span><span>{most}</span></figcaption></figure>
        : <ol className="tops">{top.slice(0, 4).map((one) => <li key={one.text}><span>{one.text}</span><i aria-hidden="true"><b style={{ width: `${(one.count / highest) * 100}%` }} /></i><em>{number(one.count)}</em></li>)}</ol>}
      <dl><div><dt>Filled</dt><dd>{share}%</dd></div><div><dt>Different</dt><dd>{number(different)}{isMore && "+"}</dd></div>{average !== null && <div><dt>Average</dt><dd>{number(average)}</dd></div>}{middle !== null && <div><dt>Middle</dt><dd>{number(middle)}</dd></div>}{wrong > 0 && <div className="bad"><dt>Don’t fit</dt><dd>{number(wrong)}</dd></div>}</dl>
    </li>
  );
}
