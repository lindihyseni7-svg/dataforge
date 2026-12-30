# DataForge

**Turns messy CSV files into clean tables, and shows every correction it made.**

Real files have dates in three formats, prices with and without a currency, the same city written in four ways, and rows that make no sense. DataForge reads such a file, suggests a recipe to clean it, and shows a proof sheet: red is what was there, blue is what it becomes. Then it loads the result into PostgreSQL, where you can sort, draw, download and share it.

![The start page of DataForge](docs/images/start.webp)

## What it does

- **Reads** a CSV file, or an address that it visits every 6 hours, day or week. It finds the separator, the encoding and the type of each column
- **Cleans** with small steps: spaces, capitals, replace, fill, filter, duplicates. A live preview shows what each one changes
- **Checks** rules: not empty, unique, in a range, one of these values. A row that breaks one is set aside with its line and the reason
- **Shows** the table with search, sorting, a chart and a download as CSV
- **Reports** for every run what was corrected, set aside and how full each column is
- **Shares** a public page with the chart and the clean table, if you want

<details><summary><b>Show picture: the recipe and the proof sheet</b></summary><br>

![Corrections in red and blue](docs/images/recipe.webp)

</details>
<details><summary><b>Show picture: the table and its chart</b></summary><br>

![A chart above the clean rows](docs/images/table.webp)

</details>
<details><summary><b>Show picture: the report of a run</b></summary><br>

![What was corrected and what was set aside](docs/images/runs.webp)

</details>

The shop orders in the pictures are made up.

## How it works

```mermaid
flowchart LR
  file[CSV file or address] --> raw[(Raw file)]
  raw --> steps[Steps] --> types[Types] --> rules[Rules]
  rules -->|good rows| table[(New table)]
  rules -->|bad rows| aside[(Set aside, with the reason)]
  table --> swap{{Takes the place<br/>of the old table}}
```

This is a small ETL pipeline (extract, transform, load):

1. A run waits in a **queue in PostgreSQL**. A worker takes it with `FOR UPDATE SKIP LOCKED`, so several servers could share the queue.
2. Each row goes through the steps, gets its types and meets the rules. It ends as *loaded*, *removed* or *rejected*, a sealed type in Java, so the compiler finds a forgotten case.
3. The good rows go into a **new table with `COPY`**. In the same transaction the new table replaces the old one.

| Decision | Why |
|---|---|
| A run that fails changes nothing | People keep the last good table when the source is broken today |
| The raw file is kept | A new recipe can start again from the original |
| Columns are found by name | A source may add or move columns. A missing one stops the run with a clear message |
| Tables have columns `c0`, `c1`, … | Nothing that a person wrote becomes a part of an SQL command |

## Security

- The server downloads addresses that people choose, so **private networks are refused** at the moment of the connection, also after a redirect. Size and time are limited.
- Every dataset is looked up together with its owner. A test tries all addresses as somebody else.
- Texts that a spreadsheet would run as a formula are made harmless in the download.
- Passwords are hashed with bcrypt. The session cookie is HttpOnly and `SameSite=Strict`.

## Built with

Java 21, Spring Boot 4, Spring Security, PostgreSQL, Flyway, React, TypeScript, JUnit, Playwright, axe, Docker, GitHub Actions

| Folder | Content |
|---|---|
| `recipe` | Reading files, types, steps and rules, without database or web |
| `data` | Downloads, datasets and the tables with clean data |
| `runs` | The queue and the way of a file into a table |
| `accounts`, `web` | Accounts and the HTTP API |
| `web/` at the top | The web app and its browser tests |

## Run it

```bash
docker compose up --build
```

Open http://localhost:5090. The API is described at `/api/description`.

To work on the code, with Java 21, Maven and Node.js 22:

```bash
docker compose up -d db
mvn spring-boot:run
npm --prefix web install && npm --prefix web run dev
```

Tests: `mvn test` needs an empty database (`TEST_DATABASE_URL`, or `dataforge_test` on this computer). `npm --prefix web run e2e` needs the app on port 5090.

| Setting | What it is for |
|---|---|
| `DATABASE_URL` | The address of the database, as `postgresql://user:password@host/name` or `jdbc:postgresql://…` |
| `DATABASE_USER`, `DATABASE_PASSWORD` | Only with a `jdbc:` address |
| `FORWARDED_HEADERS` | `native` behind a proxy, for example on Render |

## Limits

A file can have 5 MB, 100,000 rows and 60 columns, and an account 10 datasets. Dates like 3/2/2026 are read with the day first. A server that sleeps on a free plan loads files late, when somebody wakes it.

The demo uses the public earthquake list of the [U.S. Geological Survey](https://earthquake.usgs.gov/earthquakes/feed/v1.0/csv.php).

---

Created by [Arlind Hyseni](https://arlindhyseni.online)
