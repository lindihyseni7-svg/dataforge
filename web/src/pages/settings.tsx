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
    <>
      <h1>Account</h1>
      <p>{me?.isDemo ? "You are a guest without a name or an email." : `${me?.name}, ${me?.email}`}</p>
      <h2>Delete the account</h2>
      <p>Your files, tables and public pages are deleted with it.</p>
      <button type="button" className="danger" onClick={() => setAsks(true)}>Delete account</button>
      <Ask open={asks} title="Delete your account?" action="Delete everything" isBusy={remove.isPending} onYes={() => remove.mutate()} onClose={() => setAsks(false)}><p>This can’t be undone.</p><Wrong problem={remove.error} /></Ask>
    </>
  );
}
