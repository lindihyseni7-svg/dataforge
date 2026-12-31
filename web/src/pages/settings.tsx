import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { useNavigate } from "react-router";
import { call, useMe } from "../api";
import { Ask, useTitle, Wrong } from "../ui";

export function Settings() {
  useTitle("Account");
  const { data: me } = useMe();
  const client = useQueryClient();
  const navigate = useNavigate();
  const [asks, setAsks] = useState(false);
  const remove = useMutation({ mutationFn: () => call("DELETE", "/account"), onSuccess: () => { client.clear(); void navigate("/"); } });
  return (
    <div className="account">
      <h1>Account</h1>
      <p>{me?.isDemo ? "You are a guest without a name or an email." : `${me?.name}, ${me?.email}`}</p>
      <ul className="limits"><li>{me?.isDemo ? "8 datasets, for one day" : "15 datasets"}</li><li>5 MB for each file, 10 MB when it is unpacked</li><li>100,000 rows and 60 columns for each table</li><li>The last 30 runs of each dataset</li></ul>
      <h2>Delete the account</h2>
      <p>Your files, tables and public pages are deleted with it.</p>
      <button type="button" className="danger" onClick={() => setAsks(true)}>Delete account</button>
      <Ask open={asks} title="Delete your account?" action="Delete everything" isBusy={remove.isPending} onYes={() => remove.mutate()} onClose={() => setAsks(false)}><p>This can’t be undone.</p><Wrong problem={remove.error} /></Ask>
    </div>
  );
}
