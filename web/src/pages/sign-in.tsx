import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Link, useNavigate } from "react-router";
import { call, type User } from "../api";
import hammer from "../images/hammer.webp";
import { Input, Logo, useTitle, Wrong } from "../ui";

export function SignIn({ isNew }: { isNew: boolean }) {
  useTitle(isNew ? "Create an account" : "Sign in");
  const client = useQueryClient();
  const navigate = useNavigate();
  const send = useMutation({ mutationFn: (body: unknown) => call<{ user: User }>("POST", isNew ? "/account/register" : "/account/login", body), onSuccess: ({ user }) => { client.clear(); client.setQueryData(["me"], user); void navigate("/desk"); } });
  return (
    <main className="gate">
      <div className="gate-form"><Logo />
      <h1>{isNew ? "Create an account" : "Sign in"}</h1>
      <form onSubmit={(event) => { event.preventDefault(); send.mutate(Object.fromEntries(new FormData(event.currentTarget))); }}>
        {isNew && <Input label="Name" name="name" autoComplete="name" required maxLength={80} />}
        <Input label="Email" name="email" type="email" autoComplete="email" required maxLength={254} />
        <Input label="Password" name="password" type="password" autoComplete={isNew ? "new-password" : "current-password"} required minLength={isNew ? 8 : undefined} maxLength={72} hint={isNew ? "At least 8 letters or signs." : undefined} />
        <Wrong problem={send.error} />
        <button type="submit" disabled={send.isPending}>{isNew ? "Create the account" : "Sign in"}</button>
      </form>
      <p>{isNew ? <>You have one already? <Link to="/login">Sign in</Link></> : <>You are new here? <Link to="/register">Create an account</Link></>}</p></div>
      <img src={hammer} alt="" width={1024} height={680} />
    </main>
  );
}
