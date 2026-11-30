import { describe, expect, it } from "vitest";

import { type DomainAction, domainActionConfirmation } from "./domainActions";

const ACTIONS: DomainAction[] = ["hold", "release"];

describe("domainActionConfirmation", () => {
  it("names the domain in every confirmation", () => {
    for (const action of ACTIONS) {
      expect(
        domainActionConfirmation({ action, domainName: "Bodega SAC" }).body,
      ).toContain("Bodega SAC");
    }
  });
});
