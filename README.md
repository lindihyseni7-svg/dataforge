# DataForge

**Messy data goes in hot. A clean table comes out.**

Real files have dates in three formats, prices with and without a currency, the same city written in four ways, and rows that make no sense. DataForge reads such data from files, APIs and databases, finds the mistakes, suggests how to repair them, and shows every change before it happens. The result is a table in PostgreSQL that you can search, draw, join, download and share.

<a href="https://dataforge-dtxa.onrender.com"><img src="docs/live.svg" alt="Open the live site" width="330"></a>

*The free server sleeps when nobody uses it, so the first page can need up to a minute to load. After that it is fast. No e-mail needed.*

![The start page: a smith at an anvil, and a row of data that is being cleaned](docs/images/start.webp)

## What it does

| | |
|---|---|
| **Sources** | Excel with several sheets, CSV, JSON, NDJSON, GeoJSON, XML, HTML tables, ZIP and GZIP, pasted cells, web addresses, Google Sheets, REST APIs with pages and a key, PostgreSQL, or two datasets joined together |
| **Check** | A quality score, a profile of every column, a list of the problems with a switch for each suggested repair, and a search for personal data |
| **Pipeline** | A visual builder with 12 kinds of steps. Drag them, add one in between, undo. The numbers and the rows before and after follow at once |
| **Rules** | Not empty, unique, in a range, one of these values. A row that breaks one is set aside with its line and the reason |
| **Catalog** | Search by name, column or tag, with descriptions and a dictionary of the columns |
| **Lineage** | A map of what is made from what. For each column you see its way through the steps, and what would notice if it goes away |
| **Changes** | A column that is new, gone, renamed or of another type is noticed. For a renamed one DataForge asks before it goes on |
| **Runs** | By hand, by a schedule, or because a source changed. Each one has a report and the quality before and after |
| **Personal data** | Names, emails, phones, bank accounts, cards and IP addresses are found. A step can hide them, keep the last signs, or turn them into codes |

<details><summary><b>Show picture: the check of a file</b></summary><br>

![The score of a file and the problems that were found](docs/images/check.webp)

</details>
<details><summary><b>Show picture: the pipeline</b></summary><br>

![Steps as connected boxes, with the rows before and after below](docs/images/pipeline.webp)

</details>
<details><summary><b>Show picture: the map</b></summary><br>

![Which dataset is made from which](docs/images/map.webp)

</details>
<details><summary><b>Show picture: the way of a column</b></summary><br>

![The steps that change a column, and what depends on it](docs/images/columns.webp)

</details>
<details><summary><b>Show picture: the runs</b></summary><br>

![The quality of each run and what was corrected](docs/images/runs.webp)

</details>
<details><summary><b>Show picture: the table and its chart</b></summary><br>

![A chart above the clean rows](docs/images/table.webp)

</details>
<details><summary><b>Show picture: on a phone</b></summary><br>

![Three pages on a phone with dark colors](docs/images/phone.webp)

</details>

The orders, customers and deliveries of the demo are made up. The earthquakes are real, from the [U.S. Geological Survey](https://earthquake.usgs.gov/earthquakes/feed/v1.0/csv.php).

## How it works

```mermaid
flowchart LR
  subgraph Sources
    file[Files and text]
    web[Addresses and APIs]
    db[(PostgreSQL)]
    join[Two datasets]
  end
  file & web & db & join --> reader[Reader<br/>one table of texts]
  reader --> raw[(Raw data)]
  raw --> profile[Profile, score<br/>and suggestions]
  profile -. switched on .-> steps
  raw --> steps[Steps] --> types[Types] --> rules[Rules]
  rules -->|good rows| table[(New table)]
  rules -->|bad rows| aside[(Set aside,<br/>with the reason)]
  table --> swap{{Takes the place<br/>of the old table}}
  swap -.->|runs the datasets<br/>made from it| join
```

1. Every format becomes the same thing: a table of texts. All the rest of the code knows only that.
2. A run waits in a **queue in PostgreSQL**. A worker takes it with `FOR UPDATE SKIP LOCKED`, so several servers could share the queue.
3. Each row goes through the steps, gets its types and meets the rules. It ends as *loaded*, *removed* or *rejected*, a sealed type in Java, so the compiler finds a forgotten case.
4. The good rows go into a **new table with `COPY`**. In the same transaction the new table replaces the old one.

| Decision | Why |
|---|---|
| A run that fails changes nothing | People keep the last good table when the source is broken today |
| The raw data is kept | A new pipeline can start again from the original |
| Columns are found by name | A source may move its columns. A missing one stops the run with a clear message |
| Tables have columns `c0`, `c1`, … | Nothing that a person wrote becomes a part of an SQL command |
| Suggestions come from fixed rules, not from AI | The same file always gets the same answer, and each one can be explained and tested |
| Two demos are filled before anybody asks | Filling one takes many seconds on the free server. They wait in the database, so one is ready also after the server slept |
| The preview runs the real pipeline | What you see is what the run does. There is no second version of the logic in the browser |

### The quality score

Four shares that are counted, added and rounded down. The code is in [`Quality.java`](src/main/java/online/arlindhyseni/dataforge/recipe/Quality.java).

| Share | Points | What is counted |
|---|---|---|
| Complete | 30 | Cells that have a value. "n/a" and "-" are not a value |
| Correct | 30 | Filled cells that fit the type of their column |
| Unique | 20 | Rows that are there only once |
| Even | 20 | Values written like the others: the same capitals, the same form of dates, no extra spaces |

A dataset can have a lowest score. When a new file is under it, the run stops and the old table stays.

## Security

- The server opens addresses that people choose, so **private networks are refused** at the moment of the connection, also after a redirect, for databases too. Size, time and the number of pages are limited.
- Another database is read in a **read-only transaction**.
- Passwords of databases and keys of APIs are encrypted with AES-GCM and never leave the server again. Without `SECRETS_KEY` they are used once and not saved. A key is not sent along to a redirect.
- Every dataset is looked up together with its owner. A test tries all addresses as somebody else.
- XML is read without outside entities, and packed files are limited after they are unpacked.
- Texts that a spreadsheet would run as a formula are made harmless in the download.
- Account passwords are hashed with bcrypt. The session cookie is HttpOnly and `SameSite=Strict`.
- Created, changed, shared, deleted, stopped: every important action is written into a history.

## Built with

Java 21, Spring Boot 4, Spring Security, PostgreSQL, Flyway, fastexcel, jsoup, React, TypeScript, JUnit, Vitest, Playwright, axe, Docker, GitHub Actions

| Folder | Content |
|---|---|
| `read` | From Excel, JSON, XML, HTML and packed files to one table of texts |
| `recipe` | Types, steps, rules, profile, score and suggestions, without database or web |
| `data` | Sources, datasets, history and the tables with clean data |
| `runs` | The queue and the way of the data into a table |
| `accounts`, `web` | Accounts and the HTTP API |
| `web/` at the top | The web app and its browser tests |

## Run it

```bash
docker compose up --build
```

Open http://localhost:5090. The API is described at `/api/description`, and `/api/health` tells if the app and its database work.

To work on the code, with Java 21, Maven and Node.js 22:

```bash
docker compose up -d db
mvn spring-boot:run
npm --prefix web install && npm --prefix web run dev
```

Tests: `mvn test` needs an empty database (`TEST_DATABASE_URL`, or `dataforge_test` on this computer). `npm --prefix web test` needs nothing. `npm --prefix web run e2e` needs the app on port 5090, and checks every page with axe too.

| Setting | What it is for |
|---|---|
| `DATABASE_URL` | The address of the database, as `postgresql://user:password@host/name` or `jdbc:postgresql://…` |
| `DATABASE_USER`, `DATABASE_PASSWORD` | Only with a `jdbc:` address |
| `SECRETS_KEY` | A long random text that encrypts saved passwords and keys. When it changes, the old ones can't be read any more |
| `FORWARDED_HEADERS` | `native` behind a proxy, for example on Render |

## Limits

- A source can have 5 MB, or 10 MB when it is unpacked, 100,000 rows and 60 columns. An account has 15 datasets.
- Everything of a run is in memory. That is fine for these sizes and wrong for much bigger ones.
- The connection to another PostgreSQL is encrypted, but its certificate is not checked. MySQL and other databases can't be read yet.
- A Google Sheet has to be open for everybody with the link. There is no sign-in with Google.
- Dates like 3/2/2026 are read with the day first.
- Personal data is found by patterns and by names of columns. It is a help and not a guarantee. The raw data stays readable for its owner, also when the table hides it.
- There are no teams: a dataset belongs to one account, and the public page is the only way to share it.
- A server that sleeps on a free plan loads its sources late, when somebody wakes it.

## Photos

All are from Flickr under [CC BY 2.0](https://creativecommons.org/licenses/by/2.0/), cropped and made smaller: [Drill Bit Maker](https://www.flickr.com/photos/beigephotos/2169097923) by Michael Pereckas, [SP 10-0055-006](https://www.flickr.com/photos/nzdefenceforce/7458320096) by the New Zealand Defence Force, [Le forgeron à la fête des remparts de Chatenois (67)](https://www.flickr.com/photos/pernmith/14313503248) by Pernmith.

---

Created by [Arlind Hyseni](https://arlindhyseni.online)

[MIT License](LICENSE). The photos keep their own licence, CC BY 2.0.
