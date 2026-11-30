import { describe, expect, it } from "vitest";

import { domainRoleAllows } from "./useDomainRole";

describe("domainRoleAllows", () => {
  it("lets a stronger role do what a weaker one may", () => {
    expect(domainRoleAllows({ role: "owner", minimum: "operator" })).toBe(true);
    expect(domainRoleAllows({ role: "operator", minimum: "operator" })).toBe(
      true,
    );
    expect(domainRoleAllows({ role: "viewer", minimum: "operator" })).toBe(
      false,
    );
  });

  it("allows nothing without a known role", () => {
    expect(domainRoleAllows({ role: undefined, minimum: "viewer" })).toBe(
      false,
    );
    expect(domainRoleAllows({ role: "billing", minimum: "viewer" })).toBe(
      false,
    );
  });
});
