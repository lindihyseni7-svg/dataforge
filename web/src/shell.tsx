import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Link, Navigate, NavLink, Outlet, useNavigate } from "react-router";
import { call, useMe } from "./api";
import { Footer, Loading, Logo, Wrong } from "./ui";

export function Shell() {
  const me = useMe();
  const client = useQueryClient();
  const navigate = useNavigate();
  const leave = useMutation({ mutationFn: () => call("POST", "/account/logout"), onSuccess: () => { client.clear(); void navigate("/"); } });
  if (me.isPending) return <Loading />;
  if (me.error) return <main className="page"><Wrong problem={me.error} /></main>;
  if (!me.data) return <Navigate to="/login" replace />;
  return (
    <>
      <a href="#content" className="skip">Skip to the content</a>
      <header className="bar">
        <Logo />
        <nav aria-label="Main"><NavLink to="/desk">Datasets</NavLink><NavLink to="/settings">Account</NavLink></nav>
        <button type="button" className="link" onClick={() => leave.mutate()}>Sign out</button>
      </header>
      {me.data.isDemo && <p className="notice">You are a guest. Everything here is deleted after a day. <Link to="/register">Create an account</Link></p>}
      <main id="content" className="page"><Outlet /></main>
      <Footer />
    </>
  );
}
