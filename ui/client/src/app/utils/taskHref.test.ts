import { describe, expect, it } from "vitest";

import { extractTaskDomain, extractTaskId } from "./taskHref";

describe("taskHref", () => {
  it("reads the domain and id of a task href", () => {
    const href =
      "/xhandler/default/api/v1/tasks/01a22e60-8fff-701e-b8eb-59605cd3ec3e/";
    expect(extractTaskDomain(href)).toBe("default");
    expect(extractTaskId(href)).toBe("01a22e60-8fff-701e-b8eb-59605cd3ec3e");
  });

  it("answers nothing for another href", () => {
    expect(extractTaskId("/xhandler/default/api/v1/domains/x/")).toBe("");
  });
});
