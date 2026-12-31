import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";

test.use({ contextOptions: { reducedMotion: "reduce" } });

/** Every page has to work with a screen reader, may not be wider than the window and may not throw. */
async function look(page: Page, name: string) {
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  await page.waitForLoadState("networkidle");
  const { violations } = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"]).analyze();
  expect.soft(violations.map(({ id, nodes }) => `${name}: ${id} ${nodes[0]?.html} ${nodes[0]?.failureSummary}`)).toEqual([]);
  expect.soft(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth), `${name} is too wide`).toBeLessThanOrEqual(0);
}
const watch = (page: Page) => page.on("pageerror", (error) => expect.soft(error.message, "an error on the page").toBe(""));

const people = "Id;Name;City;Born\n1; Arta ;Peja;03/02/1999\n2;Besa;PEJA;1998-07-01\n2;Besa;PEJA;1998-07-01\n3;Driton;Prizren;soon\n4;Era;Prizren;2001-12-24\n5;Fisnik;Prizren;1990-01-01\n6;Gent;Prizren;1991-01-01\n7;Hana;Prizren;1992-01-01\n8;Ilir;Prizren;1993-01-01\n9;Jon;Prizren;1994-01-01\n10;Kaltrina;Prizren;1995-01-01\n11;Lule;Prizren;1996-01-01\n";
const csv = (text: string, name = "our_people.csv") => ({ name, mimeType: "text/csv", buffer: Buffer.from(text) });

test("somebody cleans a file, publishes it and deletes the account", async ({ page, browser }) => {
  watch(page);
  await page.goto("/register");
  await look(page, "register");
  await page.getByLabel("Name").fill("Ana Krasniqi");
  await page.getByLabel("Email").fill(`ana.${Date.now()}@example.com`);
  await page.getByLabel("Password").fill("a long password");
  await page.getByRole("button", { name: "Create the account" }).click();
  await look(page, "empty catalog");
  await page.getByRole("main").getByRole("link", { name: "Add data" }).click();
  await page.locator("input[type=file]").setInputFiles(csv(people));
  await expect(page.getByLabel("Name")).toHaveValue("our people");
  await look(page, "new");
  await page.getByRole("button", { name: "Read and check" }).click();

  // The check finds the spaces, the capitals and the duplicate, and one of them is switched off and on again.
  const twice = page.getByRole("switch", { name: /there twice/ });
  await expect(twice).toBeChecked();
  await twice.click();
  await expect(twice).not.toBeChecked();
  await twice.click();
  await look(page, "check");
  await page.getByRole("button", { name: "Go to the pipeline" }).click();

  const tally = page.locator(".tools").getByRole("status");
  await expect(tally).toContainText("10 go into the table, 1 is taken out, 1 is set aside");
  await expect(page.getByRole("row", { name: /Besa/ }).first().locator("ins").first()).toHaveText("Peja");
  await page.getByRole("button", { name: "Add a rule" }).click();
  const rule = page.locator(".rules li").last();
  await rule.getByLabel("Column").selectOption("City");
  await rule.getByLabel("Rule", { exact: true }).selectOption("ONE_OF");
  await rule.getByLabel("Values, with commas between").fill("Prizren, Gjakova");
  await expect(tally).toContainText("8 go into the table");
  await rule.getByRole("button", { name: /^Remove the rule/ }).click();
  await expect(tally).toContainText("10 go into the table");

  // A step in between, moved with the keyboard, calculates a new column. Undo takes it back.
  await page.getByRole("button", { name: "Add a step at the start" }).click();
  await look(page, "steps to add");
  await page.getByRole("button", { name: /^Take a part/ }).click();
  await page.getByLabel("Name of the new column").fill("Year of birth");
  await page.getByLabel("Take from").selectOption("Born");
  await page.getByLabel("Which part").selectOption("YEAR");
  await expect(page.getByRole("columnheader", { name: /Year of birth/ })).toBeVisible();
  await expect(page.getByRole("row", { name: /Arta/ }).locator("ins", { hasText: /^1999$/ })).toBeVisible();
  await page.getByRole("button", { name: "Later", exact: true }).click();
  await page.getByRole("button", { name: "Remove step" }).click();
  await expect(page.getByRole("columnheader", { name: /Year of birth/ })).toHaveCount(0);
  await page.getByRole("button", { name: "Undo" }).click();
  await expect(page.getByRole("columnheader", { name: /Year of birth/ })).toBeVisible();
  await page.getByRole("button", { name: /^Table/ }).click();
  await page.getByLabel("New name of Born").fill("Birthday");
  await look(page, "pipeline");
  await page.getByRole("button", { name: "Make the table" }).click();

  await expect(page.getByRole("heading", { name: "10 rows" })).toBeVisible({ timeout: 15_000 });
  await expect(page.getByRole("cell", { name: "3 Feb 1999" })).toBeVisible();
  await page.getByLabel("for each").selectOption("City");
  await page.getByRole("button", { name: "Peja" }).click();
  await expect(page.getByRole("heading", { name: "2 rows" })).toBeVisible();
  const download = page.waitForEvent("download");
  await page.getByRole("link", { name: "Download as CSV" }).click();
  expect((await download).suggestedFilename()).toBe("our people.csv");
  await page.getByRole("button", { name: "Show this chart first" }).click();
  await expect(page.getByRole("button", { name: "Shown first" })).toBeVisible();

  // The next version of the file has another name for a column.
  await page.getByRole("link", { name: "Share and settings" }).click();
  await page.getByLabel("New version of the file").setInputFiles(csv(people.replace("Born", "Date of birth").replace("11;Lule", "12;Mira;Peja;1997-01-01\n11;Lule")));
  await expect(page.getByRole("heading", { name: "Which column is it now?" })).toBeVisible();
  await page.getByLabel("Born").selectOption("Date of birth");
  await look(page, "settings");
  await page.getByRole("button", { name: "Use these and run" }).click();
  await expect(page.getByText("11 rows, loaded")).toBeVisible({ timeout: 15_000 });

  await page.getByRole("button", { name: "Make a public page" }).click();
  const link = await page.getByRole("link", { name: /\/p\// }).getAttribute("href");
  const visitor = await (await browser.newContext({ reducedMotion: "reduce" })).newPage();
  watch(visitor);
  await visitor.goto(link!);
  await expect(visitor.getByRole("heading", { name: "Rows by City" })).toBeVisible();
  await expect(visitor.getByRole("heading", { name: "11 rows" })).toBeVisible();
  await look(visitor, "public page");
  await page.getByRole("button", { name: "Stop sharing" }).click();
  await expect(page.getByRole("button", { name: "Make a public page" })).toBeVisible();
  await visitor.reload();
  await expect(visitor.getByRole("heading", { name: "This page is not here" })).toBeVisible();
  await visitor.context().close();
  await page.getByRole("link", { name: "History" }).click();
  await expect(page.getByText("our_people.csv").first()).toBeVisible();

  await page.getByRole("link", { name: "Account" }).click();
  await look(page, "account");
  await page.getByRole("button", { name: "Delete account" }).click();
  await page.getByRole("button", { name: "Delete everything" }).click();
  await expect(page).toHaveURL("/");
  await page.goto("/desk");
  await expect(page).toHaveURL("/login");
});

test("a visitor looks around in the demo", async ({ page }) => {
  watch(page);
  await page.goto("/");
  await expect(page.getByRole("button", { name: "Next row" })).toBeVisible({ timeout: 10_000 });
  await look(page, "start");
  await page.getByRole("button", { name: "Next row" }).click();
  await expect(page.getByText("10142", { exact: true })).toBeVisible();
  await page.getByRole("button", { name: "Try it with messy data" }).first().click();
  await expect(page.getByRole("heading", { name: "Catalog" })).toBeVisible({ timeout: 15_000 });
  await look(page, "catalog");
  await page.getByRole("searchbox").fill("bank");
  await expect(page.getByRole("link", { name: "Shop orders (made up)" })).toBeHidden();
  await page.getByRole("searchbox").fill("");

  await page.getByRole("link", { name: "Map" }).click();
  await page.getByRole("button", { name: /^Customers/ }).click();
  await expect(page.getByRole("status")).toContainText("is used by Orders with their customers");
  await look(page, "map");
  await page.getByRole("link", { name: "Open it" }).click();
  await page.getByRole("link", { name: "Columns" }).click();
  await page.getByRole("button", { name: /^Email/ }).click();
  await expect(page.getByText("which are hidden in the table")).toBeVisible();
  await look(page, "columns");
  await page.getByRole("link", { name: "Table", exact: true }).click();
  await expect(page.getByRole("heading", { name: "24 rows" })).toBeVisible();
  await expect(page.getByText("@example")).toHaveCount(0);

  await page.getByRole("link", { name: "Catalog" }).first().click();
  await page.getByRole("link", { name: "Shop orders (made up)" }).click();
  await page.getByLabel("Show", { exact: true }).selectOption("SUM");
  await page.getByLabel("of", { exact: true }).selectOption("Total");
  await expect(page.getByRole("heading", { name: "Sum of Total by Date" })).toBeVisible();
  await page.getByRole("slider").press("ArrowRight");
  await expect(page.getByText(/Jan 2026: /).first()).toBeVisible();
  await look(page, "table");
  await page.getByRole("link", { name: "Runs" }).click();
  await expect(page.getByText("Pieces: 1500 is more than 100")).toBeVisible();
  await expect(page.getByText("Paid is new")).toBeVisible();
  await look(page, "runs");
  await page.getByRole("link", { name: "History" }).click();
  await look(page, "history");
});

test("text, an example and two datasets together", async ({ page }) => {
  watch(page);
  await page.goto("/register");
  await page.getByLabel("Name").fill("Ben Krasniqi");
  await page.getByLabel("Email").fill(`ben.${Date.now()}@example.com`);
  await page.getByLabel("Password").fill("a long password");
  await page.getByRole("button", { name: "Create the account" }).click();
  await expect(page.getByRole("heading", { name: "Catalog" })).toBeVisible();
  const paste = async (name: string, text: string) => {
    await page.goto("/desk/new?from=PASTE");
    await page.getByLabel("The table").fill(text);
    await page.getByLabel("Name").fill(name);
    await page.getByRole("button", { name: "Read and check" }).click();
    await page.getByRole("button", { name: "Go to the pipeline" }).click();
    await page.getByRole("button", { name: "Make the table" }).click();
    await expect(page.getByRole("heading", { name: "2 rows" })).toBeVisible({ timeout: 15_000 });
  };
  await paste("Cities", "City\tPeople\nPeja\t12\nPrizren\t18");
  await paste("Shops", "Shop\tCity\nNorth\tPeja\nSouth\tGjakova");
  await page.goto("/desk/new?from=JOIN");
  await page.getByLabel("Take").selectOption("Shops");
  await page.getByLabel("Add from").selectOption("Cities");
  await look(page, "join");
  await page.getByRole("button", { name: "Read and check" }).click();
  await page.getByRole("button", { name: "Go to the pipeline" }).click();
  await page.getByRole("button", { name: "Make the table" }).click();
  await expect(page.getByRole("row", { name: /North Peja 12/ })).toBeVisible({ timeout: 15_000 });
  for (const from of ["ADDRESS", "API", "DATABASE"]) { await page.goto(`/desk/new?from=${from}`); await look(page, from); }
  await page.goto("/desk/new?from=SAMPLE");
  await look(page, "samples");
  await page.getByRole("button", { name: /^Use .*eliver/ }).click();
  await expect(page.getByRole("heading", { name: "Problems" })).toBeVisible();
  await look(page, "check of an example");
});

test("everything fits on a phone, also in the dark", async ({ browser }) => {
  const context = await browser.newContext({ viewport: { width: 375, height: 800 }, colorScheme: "dark", reducedMotion: "reduce" });
  const page = await context.newPage();
  watch(page);
  await page.goto("/photos");
  await look(page, "phone photos");
  await page.goto("/");
  await look(page, "phone start");
  await page.getByRole("button", { name: "Try it with messy data" }).first().click();
  await expect(page.getByRole("heading", { name: "Catalog" })).toBeVisible({ timeout: 15_000 });
  await look(page, "phone catalog");
  await page.getByRole("link", { name: "Map" }).click();
  await look(page, "phone map");
  await page.getByRole("link", { name: "Add data" }).click();
  await look(page, "phone new");
  await page.getByRole("link", { name: "Catalog" }).click();
  await page.getByRole("link", { name: "Shop orders (made up)" }).click();
  await expect(page.getByRole("slider")).toBeVisible();
  await look(page, "phone table");
  for (const [part, sign] of [["Check", "Problems"], ["Pipeline", "Before and after"], ["Columns", "Its way"], ["Runs", "What was set aside"], ["Share and settings", "Public page"]] as const) {
    await page.getByRole("link", { name: part, exact: true }).click();
    await expect(page.getByRole("heading", { name: sign })).toBeVisible();
    await look(page, `phone ${part}`);
  }
  await context.close();
});
