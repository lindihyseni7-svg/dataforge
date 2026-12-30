import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";

/** Every page has to work with a screen reader and may not be wider than the window. */
async function look(page: Page, name: string) {
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
  const { violations } = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"]).analyze();
  expect(violations.map(({ id, nodes }) => `${name}: ${id} ${nodes[0]?.html}`)).toEqual([]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth - innerWidth), `${name} is too wide`).toBeLessThanOrEqual(0);
  if (process.env.SCREENSHOTS) await page.screenshot({ path: `${process.env.SCREENSHOTS}/${name}.png`, fullPage: true });
}

const people = "Id;Name;City;Born\n1; Arta ;Peja;03/02/1999\n2;Besa;PEJA;1998-07-01\n2;Besa;PEJA;1998-07-01\n3;Driton;Prizren;soon\n4;Era;Prizren;2001-12-24\n5;Fisnik;Prizren;1990-01-01\n6;Gent;Prizren;1991-01-01\n7;Hana;Prizren;1992-01-01\n8;Ilir;Prizren;1993-01-01\n9;Jon;Prizren;1994-01-01\n10;Kaltrina;Prizren;1995-01-01\n11;Lule;Prizren;1996-01-01\n";

test("somebody cleans a file, publishes it and deletes the account", async ({ page, browser }) => {
  await page.goto("/register");
  await look(page, "register");
  await page.getByLabel("Name").fill("Ana Krasniqi");
  await page.getByLabel("Email").fill(`ana.${Date.now()}@example.com`);
  await page.getByLabel("Password").fill("a long password");
  await page.getByRole("button", { name: "Create the account" }).click();
  await page.getByRole("link", { name: "Add a file" }).click();
  await page.getByText("Drop a CSV file here").locator("..").locator("input").setInputFiles({ name: "our_people.csv", mimeType: "text/csv", buffer: Buffer.from(people) });
  await expect(page.getByLabel("Name")).toHaveValue("our people");
  await look(page, "new");
  await page.getByRole("button", { name: "Read the file" }).click();

  // The suggestion finds the spaces, the capitals and the duplicate.
  const tally = page.getByText("go into the table");
  await expect(tally).toContainText("10 go into the table, 1 are taken out, 1 is set aside");
  await expect(page.locator("tr", { hasText: "Besa" }).first().locator("ins").first()).toHaveText("Peja");
  await page.getByRole("button", { name: "Add a rule" }).click();
  const rule = page.getByRole("listitem").filter({ has: page.getByLabel("Remove rule 2") });
  await rule.getByLabel("Column").selectOption("City");
  await rule.getByLabel("Rule", { exact: true }).selectOption("ONE_OF");
  await rule.getByLabel("Values, with commas between").fill("Prizren, Gjakova");
  await expect(tally).toContainText("8 go into the table");
  await rule.getByRole("button", { name: "Remove rule 2" }).click();
  await expect(tally).toContainText("10 go into the table");
  await page.getByLabel("New name of Born").fill("Birthday");
  await look(page, "recipe");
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

  await page.getByRole("link", { name: "Share and settings" }).click();
  await page.getByRole("button", { name: "Make a public page" }).click();
  const link = await page.getByRole("link", { name: /\/p\// }).getAttribute("href");
  await look(page, "settings");
  const visitor = await (await browser.newContext()).newPage();
  await visitor.goto(link!);
  await expect(visitor.getByRole("heading", { name: "Rows by City" })).toBeVisible();
  await expect(visitor.getByRole("heading", { name: "10 rows" })).toBeVisible();
  await page.getByRole("button", { name: "Stop sharing" }).click();
  await expect(page.getByRole("button", { name: "Make a public page" })).toBeVisible();
  await visitor.reload();
  await expect(visitor.getByRole("heading", { name: "This page is not here" })).toBeVisible();
  await visitor.context().close();

  await page.getByRole("link", { name: "Account" }).click();
  await page.getByRole("button", { name: "Delete account" }).click();
  await page.getByRole("button", { name: "Delete everything" }).click();
  await expect(page).toHaveURL("/");
  await page.goto("/desk");
  await expect(page).toHaveURL("/login");
});

test("a visitor tries the messy file", async ({ page }) => {
  await page.goto("/");
  await look(page, "start");
  await page.getByRole("button", { name: "Result", exact: true }).click();
  await expect(page.getByRole("cell", { name: "2026-02-03" })).toBeVisible();
  await page.getByRole("button", { name: "Try it with a messy file" }).click();
  await expect(page.getByText("470 rows")).toBeVisible({ timeout: 15_000 });
  await look(page, "desk");
  await page.getByRole("link", { name: "Shop orders (made up)" }).click();
  await page.getByLabel("Show", { exact: true }).selectOption("SUM");
  await page.getByLabel("of", { exact: true }).selectOption("Total");
  await expect(page.getByRole("heading", { name: "Sum of Total by Date" })).toBeVisible();
  await page.getByRole("slider").press("ArrowRight");
  await expect(page.getByText(/Jan 2026: /).first()).toBeVisible();
  await look(page, "table");
  await page.getByRole("link", { name: "Runs" }).click();
  await expect(page.getByText("Pieces: 1500 is more than 100")).toBeVisible();
  await look(page, "runs");
  await page.getByRole("link", { name: "Recipe" }).click();
  await expect(page.getByText("go into the table")).toContainText("470");
  await look(page, "demo-recipe");
});

test("everything fits on a phone, also in the dark", async ({ browser }) => {
  const context = await browser.newContext({ viewport: { width: 375, height: 800 }, colorScheme: "dark", reducedMotion: "reduce" });
  const page = await context.newPage();
  await page.goto("/");
  await look(page, "phone-start");
  await page.getByRole("button", { name: "Try it with a messy file" }).click();
  await expect(page.getByText("470 rows")).toBeVisible({ timeout: 15_000 });
  await look(page, "phone-desk");
  await page.getByRole("link", { name: "Shop orders (made up)" }).click();
  await expect(page.getByRole("slider")).toBeVisible();
  await look(page, "phone-table");
  await page.getByRole("link", { name: "Runs" }).click();
  await expect(page.getByText("What was set aside")).toBeVisible();
  await look(page, "phone-runs");
  await page.getByRole("link", { name: "Recipe" }).click();
  await expect(page.getByText("go into the table")).toBeVisible();
  await look(page, "phone-recipe");
  await context.close();
});
