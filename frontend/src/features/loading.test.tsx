// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from "@tanstack/react-query"
import { cleanup, render, screen, within } from "@testing-library/react"
import userEvent from "@testing-library/user-event"
import { MemoryRouter } from "react-router"
import { afterEach, expect, test, vi } from "vitest"
import type { LoadingResult, LoadingStatus, Refactoring } from "@/api/client"
import { getFile, getLoading, getRefactorings, loadGit, RequestError } from "@/api/client"
import { Loading } from "./Loading"
import { ProjectView } from "./ProjectView"
import { Refactorings } from "./Refactorings"
import { SourceForm } from "./SourceForm"

vi.mock("@/api/client", async (importOriginal) => ({
  ...await importOriginal<typeof import("@/api/client")>(),
  getFile: vi.fn(), getRefactorings: vi.fn(), getLoading: vi.fn(), loadGit: vi.fn(),
}))

afterEach(() => {
  cleanup()
  vi.useRealTimers()
  vi.resetAllMocks()
  vi.unstubAllGlobals()
})

function renderPage(page: React.ReactNode) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(
    <QueryClientProvider client={client}>
      <MemoryRouter>{page}</MemoryRouter>
    </QueryClientProvider>,
  )
  return userEvent.setup()
}

test("a browser without direct folder access can still submit a public Git URL with a revision", async () => {
  const submit = vi.fn()
  const user = renderPage(<SourceForm submit={submit} />)
  const load = screen.getByRole("button", { name: "Load project" })
  expect(load.hasAttribute("disabled")).toBe(true)
  expect(screen.getByText(/Direct folder access requires/)).toBeDefined()
  await user.click(screen.getByRole("radio", { name: "Git" }))
  const url = screen.getByLabelText("Repository URL")
  for (const invalid of ["ssh://git@example.org/demo", "https://user:secret@example.org/demo"]) {
    await user.type(url, invalid)
    expect(load.hasAttribute("disabled")).toBe(true)
    await user.clear(url)
  }
  await user.type(url, "https://example.org/demo")
  await user.type(screen.getByLabelText(/Revision/), " feature/demo ")
  await user.click(load)
  expect(submit).toHaveBeenCalledWith({
    type: "GIT",
    repository: "https://example.org/demo",
    revision: "feature/demo",
  })
})

test("list sorts by update date, filters by name, and disallows blank names", async () => {
  const record: Refactoring = {
    id: "first", name: "First", version: 1, lastCompletedStage: null,
    createdAt: "2026-01-02T12:00:00Z", updatedAt: "2026-01-02T12:00:00Z",
  }
  vi.mocked(getRefactorings).mockResolvedValue([
    record,
    { ...record, id: "second", name: "Newer", updatedAt: "2026-05-20T12:00:00Z", lastCompletedStage: "LOADING" },
  ])
  const user = renderPage(<Refactorings />)
  const links = within(await screen.findByRole("table")).getAllByRole("link", { name: /^(Newer|First)$/ })
  expect(links.map(link => link.textContent)).toEqual(["Newer", "First"])
  await user.type(screen.getByRole("searchbox"), "fIRs")
  expect(screen.queryByText("Newer")).toBeNull()
  await user.click(screen.getByRole("button", { name: "New refactoring" }))
  await user.type(screen.getByLabelText("Name"), "   ")
  expect(screen.getByRole("button", { name: "Create" }).hasAttribute("disabled")).toBe(true)
})

test.each([
  ["2027-01-01T16:18:07", "Today at 16:18", "1 January 2027, 16:18:07"],
  ["2026-12-31T09:32:43", "Yesterday at 09:32", "31 December 2026, 09:32:43"],
  ["2026-12-24T14:05:12", "24 December 2026, 14:05", "24 December 2026, 14:05:12"],
  ["2026-12-04T00:05:03", "4 December 2026, 00:05", "4 December 2026, 00:05:03"],
])("list shows the local update time %s with a precise tooltip", async (localTime, label, title) => {
  vi.setSystemTime(new Date("2027-01-01T20:00:00"))
  const updatedAt = new Date(localTime).toISOString()
  vi.mocked(getRefactorings).mockResolvedValue([{
    id: "first", name: "First", version: 1, lastCompletedStage: null,
    createdAt: updatedAt, updatedAt,
  }])
  renderPage(<Refactorings />)
  const time = await screen.findByText(label, { selector: "time" })
  expect(time.getAttribute("datetime")).toBe(updatedAt)
  expect(time.title).toBe(title)
  expect(time.closest("a")?.getAttribute("href")).toBe("/refactorings/first")
})

test("tree resolves identical names in separate directories and displays unavailable previews", async () => {
  const result: LoadingResult = {
    version: 1,
    completedAt: "2026-05-01T00:00:00Z",
    source: {
      type: "FILE_SYSTEM", directoryName: "Róża", repository: null, revision: null, resolvedCommit: null,
    },
    files: ["a/logo.png", "Other folder/logo.png"].map(path => ({ path, hash: "same" })),
  }
  vi.mocked(getFile).mockRejectedValue(new Error("Binary files cannot be previewed."))
  const user = renderPage(<ProjectView id="workspace" result={result} />)
  expect(screen.queryByText("logo.png")).toBeNull()
  expect(getFile).not.toHaveBeenCalled()
  await user.click(screen.getByRole("button", { name: "Other folder" }))
  await user.click(screen.getByRole("button", { name: "logo.png" }))
  expect(getFile).toHaveBeenCalledWith("workspace", "Other folder/logo.png", result.completedAt, expect.any(AbortSignal))
  expect((await screen.findByRole("alert")).textContent).toContain("Binary files cannot be previewed.")
})

test("refreshes the loaded project when another tab replaces a file at the same path", async () => {
  const project = (directoryName: string, completedAt: string): LoadingStatus => ({
    status: "COMPLETED", operation: null, completed: null, total: null, error: null, details: null,
    result: {
      version: 1, completedAt, files: [{ path: "Course.java", hash: directoryName }],
      source: { type: "FILE_SYSTEM", directoryName, repository: null, revision: null, resolvedCommit: null },
    },
  })
  vi.mocked(getLoading)
    .mockResolvedValueOnce(project("Original", "2026-05-01T00:00:00Z"))
    .mockResolvedValue(project("Replacement", "2026-05-02T00:00:00Z"))
  vi.mocked(getFile).mockRejectedValue(new RequestError("The project has changed.", 409))
  const user = renderPage(<Loading id="workspace" />)
  await screen.findByText("Original")
  await user.click(screen.getByRole("button", { name: "Course.java" }))
  await screen.findByText("Replacement")
  expect(screen.queryByText("Original")).toBeNull()
  expect(screen.getByText("Select a file to view its contents.")).toBeDefined()
})

test("unreadable nested ignore files stop the upload and allow retry or a different source", async () => {
  vi.mocked(getLoading).mockResolvedValue({
    status: "PENDING", operation: null, completed: null, total: null, error: null, details: null, result: null,
  })
  const getFile = vi.fn().mockRejectedValue(new DOMException("Access denied", "NotAllowedError"))
  const request = vi.fn()
  vi.stubGlobal("XMLHttpRequest", request)
  vi.stubGlobal("showDirectoryPicker", async () => ({
    name: "Project",
    values: () => [{
      kind: "directory", name: "backend",
      values: () => [{ kind: "file", name: ".gitignore", getFile }],
    }],
  }))
  const user = renderPage(<Loading id="workspace" />)
  await user.click(await screen.findByRole("button", { name: "Choose folder" }))
  await user.click(screen.getByRole("button", { name: "Load project" }))
  expect((await screen.findByRole("alert")).textContent).toBe(
    "Unable to read backend/.gitignore. Check the file permissions and try again.",
  )
  await user.click(screen.getByRole("button", { name: "Retry" }))
  await user.click(await screen.findByRole("button", { name: "Change source" }))
  expect(getFile).toHaveBeenCalledTimes(2)
  expect(request).not.toHaveBeenCalled()
  expect(screen.getByRole("button", { name: "Change folder" })).toBeDefined()
})

test("a folder read error replaces the previous Git failure when changing source", async () => {
  vi.mocked(getLoading).mockResolvedValue({
    status: "FAILED", operation: null, completed: null, total: null,
    error: "Clone failed.", details: "Repository unavailable.", result: null,
  })
  vi.stubGlobal("showDirectoryPicker", async () => ({
    name: "University",
    values() { throw new Error("Permission denied.") },
  }))
  const user = renderPage(<Loading id="workspace" />)
  await user.click(await screen.findByRole("button", { name: "Change source" }))
  await user.click(screen.getByRole("button", { name: "Choose folder" }))
  await user.click(screen.getByRole("button", { name: "Load project" }))
  expect((await screen.findByRole("alert")).textContent).toBe("Permission denied.")
  expect(screen.queryByText("Repository unavailable.")).toBeNull()
})

test("restart reuses the Git source and keeps the saved project available after a failed attempt", async () => {
  const saved: LoadingResult = {
    version: 1, files: [], completedAt: "2026-05-01T00:00:00.123456Z",
    source: {
      type: "GIT", directoryName: null, repository: "https://example.org/demo.git", revision: "main",
      resolvedCommit: "a".repeat(40),
    },
  }
  const completed: LoadingStatus = {
    status: "COMPLETED", operation: null, completed: null, total: null, error: null, details: null, result: saved,
  }
  vi.mocked(getLoading)
    .mockResolvedValueOnce(completed)
    .mockResolvedValueOnce({ ...completed, status: "FAILED", error: "Clone failed." })
    .mockResolvedValue(completed)
  vi.mocked(loadGit).mockResolvedValue(undefined)
  const user = renderPage(<Loading id="workspace" />)
  const restart = () => screen.getByRole("button", { name: "Restart stage" })

  await screen.findByText("Completed")
  await user.click(restart())
  expect(screen.getByDisplayValue("https://example.org/demo.git")).toBeDefined()
  expect(screen.getByDisplayValue("main")).toBeDefined()
  expect(loadGit).not.toHaveBeenCalled()
  await user.click(screen.getByRole("button", { name: "Load project" }))
  expect(await screen.findByText("Clone failed.")).toBeDefined()
  expect(loadGit).toHaveBeenCalledWith("workspace", "https://example.org/demo.git", "main", saved.completedAt)
  expect(screen.queryByRole("button", { name: "Restart stage" })).toBeNull()
  expect(screen.getByRole("button", { name: "Retry" })).toBeDefined()
  await user.click(screen.getByRole("button", { name: "Back to project" }))
  expect(screen.getByText("Completed")).toBeDefined()
  expect(screen.getByText("https://example.org/demo.git")).toBeDefined()
  expect(restart()).toBeDefined()
})

test.each(["COMPLETED", "FAILED"])("after a conflicting start, show the other tab's %s result", async (outcome) => {
  const status: LoadingStatus = {
    status: "PENDING", operation: null, completed: null, total: null, error: null, details: null, result: null,
  }
  const failed: LoadingStatus = {
    ...status, status: "FAILED", error: "Could not save files.", details: "Storage is full.",
  }
  vi.mocked(loadGit).mockRejectedValue(new RequestError("This project is still loading.", 409))
  vi.mocked(getLoading)
    .mockResolvedValueOnce(outcome === "FAILED" ? failed : status)
    .mockResolvedValueOnce({ ...status, status: "RUNNING", operation: "Hashing files", completed: 20, total: 80 })
    .mockResolvedValue(outcome === "FAILED" ? failed : {
      ...status, status: "COMPLETED",
      result: {
        version: 1, files: [], completedAt: "2026-05-01T00:00:00Z",
        source: { type: "FILE_SYSTEM", directoryName: "Róża", repository: null, revision: null, resolvedCommit: null },
      },
    })
  const user = renderPage(<Loading id="workspace" />)
  if (outcome === "FAILED") await user.click(await screen.findByRole("button", { name: "Change source" }))
  await user.click(await screen.findByRole("radio", { name: "Git" }))
  await user.type(screen.getByLabelText("Repository URL"), "https://example.org/demo")
  await user.click(screen.getByRole("button", { name: "Load project" }))
  expect(await screen.findByText("Hashing files")).toBeDefined()
  expect(screen.queryByRole("button", { name: "Restart stage" })).toBeNull()
  expect(screen.getByRole("progressbar").getAttribute("aria-valuenow")).toBe("25")
  if (outcome === "FAILED") {
    expect((await screen.findByRole("alert")).textContent).toBe("Could not save files.")
    await user.click(screen.getByText("Technical details"))
    expect(screen.getByText("Storage is full.")).toBeDefined()
    return
  }
  expect(await screen.findByText("Completed")).toBeDefined()
  expect(screen.getByText("Róża")).toBeDefined()
  expect(screen.queryByRole("alert")).toBeNull()
})
