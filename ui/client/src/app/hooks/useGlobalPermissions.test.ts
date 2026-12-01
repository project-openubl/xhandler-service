import { describe, expect, it, vi } from "vitest";
import { renderHook } from "vitest-browser-react";

import { useMeQuery } from "@app/queries/xhandler/me";

import {
  hasGlobalPermission,
  useGlobalPermissions,
} from "./useGlobalPermissions";

vi.mock(import("@app/queries/xhandler/me"), () => ({
  useMeQuery: vi.fn(),
}));

const mockMe = (
  me: { is_platform_admin: boolean; permissions: string[] } | undefined,
) =>
  vi.mocked(useMeQuery).mockReturnValue({
    isSuccess: !!me,
    data: me,
  } as unknown as ReturnType<typeof useMeQuery>);

describe("hasGlobalPermission", () => {
  it("grants a held model permission, superuser-only actions to the superuser, and every one to it", () => {
    const viewer = {
      is_platform_admin: false,
      permissions: ["xhandler.view_group", "xhandler.view_user"],
    };
    expect(
      hasGlobalPermission({ me: viewer, permission: "xhandler.view_group" }),
    ).toBe(true);
    // pulpcore's users endpoints have no policy: superuser only, whatever the user holds
    expect(
      hasGlobalPermission({ me: viewer, permission: "xhandler.view_user" }),
    ).toBe(false);
    expect(
      hasGlobalPermission({
        me: { is_platform_admin: true, permissions: [] },
        permission: "xhandler.delete_role",
      }),
    ).toBe(true);
  });
});

describe("useGlobalPermissions", () => {
  it("opens Administración with a group permission", async () => {
    mockMe({ is_platform_admin: false, permissions: ["xhandler.view_group"] });
    const { result } = await renderHook(() => useGlobalPermissions());
    expect(result.current.canAdminister).toBe(true);
    expect(result.current.disabledProps("xhandler.add_role")).toEqual({
      isAriaDisabled: true,
      tooltipProps: { content: "No tienes permiso para crear roles." },
    });
  });

  it("keeps Administración closed without one, and until me loads", async () => {
    mockMe({
      is_platform_admin: false,
      permissions: ["xhandler.manage_roles_user"],
    });
    const { result } = await renderHook(() => useGlobalPermissions());
    expect(result.current.canAdminister).toBe(false);

    mockMe(undefined);
    const loading = await renderHook(() => useGlobalPermissions());
    expect(loading.result.current.canAdminister).toBe(false);
    expect(loading.result.current.can("xhandler.change_user")).toBe(true);
  });
});
