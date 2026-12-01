import { describe, expect, it } from "vitest";

import {
  documentIdOfResource,
  isTaskCancelable,
  isTaskState,
  isTerminalTaskState,
} from "./tasks";

describe("task state helpers", () => {
  it("knows the terminal states, canceling excluded", () => {
    expect(isTerminalTaskState("completed")).toBe(true);
    expect(isTerminalTaskState("skipped")).toBe(true);
    expect(isTerminalTaskState("failed")).toBe(true);
    expect(isTerminalTaskState("canceled")).toBe(true);
    expect(isTerminalTaskState("canceling")).toBe(false);
    expect(isTerminalTaskState("running")).toBe(false);
  });

  it("offers cancel for waiting and running tasks only", () => {
    expect(isTaskCancelable("waiting")).toBe(true);
    expect(isTaskCancelable("running")).toBe(true);
    expect(isTaskCancelable("canceling")).toBe(false);
  });

  it("recognizes the API's states", () => {
    expect(isTaskState("waiting")).toBe(true);
    expect(isTaskState("skipped")).toBe(true);
    expect(isTaskState("lost")).toBe(false);
  });
});

describe("documentIdOfResource", () => {
  it("reads the document of a document resource only", () => {
    expect(
      documentIdOfResource("document:01a21a25-d9ef-784c-b24d-c4acd2b79523"),
    ).toBe("01a21a25-d9ef-784c-b24d-c4acd2b79523");
    expect(
      documentIdOfResource(
        "shared:document:01a21a25-d9ef-784c-b24d-c4acd2b79523",
      ),
    ).toBe("01a21a25-d9ef-784c-b24d-c4acd2b79523");
    expect(documentIdOfResource("credential:abc")).toBeUndefined();
    expect(documentIdOfResource("document:not-an-id")).toBeUndefined();
  });
});
