import { describe, expect, it } from "vitest";

import {
  cancelExitUnavailable,
  type DomainAction,
  domainActionConfirmation,
} from "./domainActions";

const ACTIONS: DomainAction[] = [
  "hold",
  "release",
  "audit-hold-on",
  "audit-hold-off",
  "archive-plan-on",
  "archive-plan-off",
  "cancel-exit",
];

describe("domainActionConfirmation", () => {
  it("names the domain in every confirmation", () => {
    for (const action of ACTIONS) {
      expect(
        domainActionConfirmation({ action, domainName: "Bodega SAC" }).body,
      ).toContain("Bodega SAC");
    }
  });
});

describe("cancelExitUnavailable", () => {
  it("cancels only an exited domain's exit", () => {
    expect(cancelExitUnavailable({ status: "exited" })).toBeUndefined();
    expect(cancelExitUnavailable({ status: "active" })).toBeDefined();
  });
});
