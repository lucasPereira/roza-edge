import { randomUUID } from "node:crypto"
import { expect, test as base } from "@playwright/test"
import type { Page } from "@playwright/test"

const test = base.extend<{ workspace: { name: string; path: string } }>({
  workspace: async ({ page }, use) => {
    const name = `University System ${randomUUID()}`
    await page.goto("/")
    await page.getByRole("button", { name: "New refactoring" }).click()
    await page.getByLabel("Name", { exact: true }).fill(name)
    const created = page.waitForResponse(
      (response) =>
        response.request().method() === "POST" &&
        new URL(response.url()).pathname === "/api/refactorings",
    )
    await page.getByRole("button", { name: "Create", exact: true }).click()
    const response = await created
    expect(response.ok()).toBe(true)
    const record: unknown = await response.json()
    if (
      !record ||
      typeof record !== "object" ||
      !("name" in record) ||
      record.name !== name ||
      !("id" in record) ||
      typeof record.id !== "string" ||
      !/^[a-f0-9-]{36}$/.test(record.id)
    ) {
      throw new Error("The server did not create the requested refactoring")
    }

    const path = `/refactorings/${record.id}`
    try {
      await expect(page).toHaveURL(path)
      await use({ name, path })
    } finally {
      const cleanup = await page.request.delete(`/api${path}`)
      expect([204, 404]).toContain(cleanup.status())
    }
  },
})

async function selectProject(page: Page, contents = "class CourseTest { /* Róża */ }") {
  // Use real browser file handles. Only replace the native folder chooser.
  await page.evaluate(async (text) => {
    const storage = await navigator.storage.getDirectory()
    const project = await storage.getDirectoryHandle("University System", { create: true })
    const src = await project.getDirectoryHandle("src", { create: true })
    await src.getFileHandle("Empty #1.txt", { create: true })
    const file = await src.getFileHandle("CourseTest.java", { create: true })
    const writer = await file.createWritable()
    await writer.write(text)
    await writer.close()
    Object.defineProperty(window, "showDirectoryPicker", { configurable: true, value: async () => project })
  }, contents)
  await page.getByRole("button", { name: "Choose folder" }).click()
}

test("open the GitHub repository after the pipeline stages in a new tab", async ({ page, workspace }) => {
  const pipeline = page.getByRole("complementary", { name: "Pipeline" })
  const github = pipeline.getByRole("link", { name: /GitHub/i })
  const writing = pipeline.getByText("Writing", { exact: true })
  await expect(writing.or(github).first()).toHaveText("Writing")
  await expect(github).toBeInViewport()
  const sidebarBottom = await pipeline.evaluate((element) => element.getBoundingClientRect().bottom)
  const link = await github.evaluate((element) => {
    const { bottom, height } = element.getBoundingClientRect()
    return { bottom, height }
  })
  expect(sidebarBottom - link.bottom).toBeLessThan(link.height)

  await page.setViewportSize({ width: 390, height: 844 })
  await expect(github).not.toBeInViewport()
  await github.scrollIntoViewIfNeeded()
  await expect(github).toBeInViewport({ ratio: 1 })
  await expect(writing).toBeInViewport()

  await page.context().route("https://github.com/**", (route) => route.fulfill({ body: "" }))
  const tab = page.waitForEvent("popup")
  await github.click()
  await expect(await tab).toHaveURL("https://github.com/lucasPereira/roza-edge")
  await expect(page).toHaveURL(workspace.path)
})

test("load a folder, reopen its source, rename and delete the refactoring", async ({ page, workspace }) => {
  await selectProject(page)
  await page.getByRole("button", { name: "Load project" }).click()
  const completed = page.getByText("Completed", { exact: true })
  await expect(completed).toBeVisible()

  await page.reload()
  await expect(completed).toBeVisible()
  await page.getByRole("button", { name: "src", exact: true }).click()
  await page.getByRole("button", { name: "Empty #1.txt", exact: true }).click()
  await expect(page.locator(".monaco-editor .view-lines")).toHaveText("")
  await page.getByRole("button", { name: "CourseTest.java", exact: true }).click()
  await expect(page.locator(".monaco-editor .view-lines")).toContainText("Róża")

  await page.getByRole("link", { name: "Refactorings", exact: true }).click()
  await page.getByRole("button", { name: `Actions for ${workspace.name}` }).click()
  await page.getByRole("menuitem", { name: "Rename" }).click()
  const renamed = `Renamed ${workspace.name}`
  await page.getByLabel("Name", { exact: true }).fill(renamed)
  await page.getByRole("button", { name: "Save" }).click()
  await page.getByPlaceholder("Search refactorings").fill(renamed)
  const refactoring = page.getByRole("link", { name: renamed })
  await refactoring.click()
  await expect(page).toHaveURL(workspace.path)
  await expect(completed).toBeVisible()

  await page.getByRole("link", { name: "Refactorings", exact: true }).click()
  await page.getByRole("button", { name: `Actions for ${renamed}` }).click()
  await page.getByRole("menuitem", { name: "Delete" }).click()
  await page.getByRole("button", { name: "Delete", exact: true }).click()
  await expect(refactoring).toHaveCount(0)
  const deleted = await page.request.get(`/api${workspace.path}`)
  expect(deleted.status()).toBe(404)
})

test("filter the upload and preserve files restored by an ignored nested .gitignore", async ({ page, workspace }) => {
  await expect(page).toHaveURL(workspace.path)
  await expect(page.getByText(
    "Loading skips Git metadata and files excluded by .gitignore rules. All consulted .gitignore files are uploaded. Check for secrets before continuing.",
  )).toBeVisible()
  const uploads = await page.evaluateHandle(async () => {
    const storage = await navigator.storage.getDirectory()
    const project = await storage.getDirectoryHandle("Project", { create: true })
    const src = await project.getDirectoryHandle("src", { create: true })
    async function write(folder: FileSystemDirectoryHandle, name: string, text: string) {
      const file = await folder.getFileHandle(name, { create: true })
      const writer = await file.createWritable()
      await writer.write(text)
      await writer.close()
    }
    await write(project, ".gitignore", "*.log\nsrc/.gitignore\nbuild/\n")
    await write(src, ".gitignore", "!expected.log\n")
    await write(src, "expected.log", "restored by nested rules")
    await write(src, "case.LOG", "case-sensitive match")
    await write(src, "skip.log", "excluded-marker")
    await write(src, ".git", "excluded-marker")
    await write(await project.getDirectoryHandle("build", { create: true }), "out", "excluded-marker")
    Object.defineProperty(window, "showDirectoryPicker", { configurable: true, value: async () => project })

    // Inspect the actual FormData sent to the backend, including file parts omitted by DevTools.
    const bodies: FormData[] = []
    const send = XMLHttpRequest.prototype.send
    XMLHttpRequest.prototype.send = function (body) {
      if (body instanceof FormData) bodies.push(body)
      send.call(this, body)
    }
    return bodies
  })
  await page.getByRole("button", { name: "Choose folder" }).click()
  await page.getByRole("button", { name: "Load project" }).click()
  await expect(page.getByText("Completed", { exact: true })).toBeVisible()
  const bodies = await uploads.evaluate(forms => Promise.all(forms.map(form => new Response(form).text())))
  expect(bodies).toHaveLength(1)
  const [body] = bodies
  expect(body).toContain('"src/.gitignore"')
  expect(body).toContain("!expected.log")
  expect(body).not.toContain('"src/.git"')
  expect(body).not.toContain("src/skip.log")
  expect(body).not.toContain("build/out")
  expect(body).not.toContain("excluded-marker")

  await page.getByRole("button", { name: "src", exact: true }).click()
  await expect(page.getByRole("button", { name: "case.LOG", exact: true })).toBeVisible()
  await expect(page.getByRole("button", { name: ".gitignore", exact: true })).toHaveCount(1)
  await page.getByRole("button", { name: "expected.log", exact: true }).click()
  await expect(page.locator(".monaco-editor .view-lines")).toHaveText("restored by nested rules")
})

test("cancel a restart, then reload changed source at the same path", async ({ page, workspace }) => {
  const restart = page.getByRole("button", { name: "Restart stage" })
  const source = page.getByRole("group", { name: "Project source" })
  const load = page.getByRole("button", { name: "Load project" })

  async function expectCourseTest(marker: string) {
    await expect(page).toHaveURL(workspace.path)
    await expect(page.getByText("Completed", { exact: true })).toBeVisible()
    await page.getByRole("button", { name: "src", exact: true }).click()
    await page.getByRole("button", { name: "CourseTest.java", exact: true }).click()
    await expect(page.locator(".monaco-editor .view-lines")).toContainText(marker)
  }

  await expect(source).toBeVisible()
  await expect(restart).toBeHidden()
  await selectProject(page)
  await load.click()
  await expectCourseTest("Róża")

  await restart.click()
  await expect(source).toBeVisible()
  await expect(restart).toBeHidden()
  await page.getByRole("button", { name: "Cancel" }).click()
  await expectCourseTest("Róża")

  await restart.click()
  await selectProject(page, "class CourseTest { /* edited */ }")
  await load.click()
  await expectCourseTest("edited")
  await page.reload()
  await expectCourseTest("edited")
})

test("retry a blocked Git source and switch to a folder in the same workspace", async ({ page, workspace }) => {
  await page.getByRole("radio", { name: "Git" }).check()
  await page.getByLabel("Repository URL").fill("https://127.0.0.1/blocked.git")
  for (const name of ["Load project", "Retry"]) {
    const response = page.waitForResponse(`/api${workspace.path}/loading/git`)
    await page.getByRole("button", { name }).click()
    expect((await response).status()).toBe(202)
    await expect(page.getByText("Failed", { exact: true })).toBeVisible()
  }

  await page.getByRole("button", { name: "Change source" }).click()
  await page.getByRole("radio", { name: "File system" }).check()
  await selectProject(page)
  await page.getByRole("button", { name: "Load project" }).click()
  await expect(page.getByText("Completed", { exact: true })).toBeVisible()
  await expect(page).toHaveURL(workspace.path)
})
