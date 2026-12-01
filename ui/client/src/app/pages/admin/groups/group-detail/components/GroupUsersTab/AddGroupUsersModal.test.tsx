import { describe, expect, it, vi } from "vitest";
import { render } from "vitest-browser-react";

import type { GroupView, UserView } from "@app/client/xhandler";
import { useGroupUsersAddMutation } from "@app/queries/xhandler/groups";
import { useUsersListQuery } from "@app/queries/xhandler/users";

import { AddGroupUsersModal } from "./AddGroupUsersModal";

vi.mock(import("@app/hooks/useNotifications"), () => ({
  useNotifications: vi.fn(() => ({ addNotification: vi.fn() })),
}));
// The real hook needs a router even for "state": keep each piece in React state
vi.mock(import("@app/hooks/usePersistentState"), async () => {
  const { useState } = await import("react");
  return {
    definePersistentState: ((definition: unknown) => definition) as never,
    usePersistentState: (({ defaultValue }: { defaultValue: unknown }) =>
      useState(defaultValue)) as never,
  };
});
vi.mock(import("@app/queries/xhandler/users"), () => ({
  useUsersListQuery: vi.fn(),
}));
vi.mock(import("@app/queries/xhandler/groups"), () => ({
  useGroupUsersAddMutation: vi.fn(),
}));

const group: GroupView = {
  xh_href: "/xhandler/default/api/v1/groups/g1/",
  prn: "prn:xhandler.group:g1",
  id: "g1",
  name: "contadores",
  xh_created: "2026-11-01T10:00:00Z",
};

const user = (
  id: string,
  username: string,
  groups: UserView["groups"] = [],
): UserView => ({
  xh_href: `/xhandler/default/api/v1/users/${id}/`,
  prn: `prn:xhandler.user:${id}`,
  id,
  kind: "user",
  username,
  email: `${username}@example.com`,
  first_name: username.toUpperCase(),
  last_name: "Pérez",
  is_active: true,
  date_joined: "2026-11-01T10:00:00Z",
  groups,
});

const setUp = () => {
  const mutate = vi.fn();
  vi.mocked(useUsersListQuery).mockReturnValue({
    data: {
      results: [
        user("u1", "alice"),
        user("u2", "bob", [{ id: "g1", name: "contadores" }]),
        user("u3", "carol"),
      ],
      count: 3,
      next: null,
      previous: null,
    },
    isLoading: false,
    error: null,
  } as unknown as ReturnType<typeof useUsersListQuery>);
  vi.mocked(useGroupUsersAddMutation).mockReturnValue({
    mutate,
    isPending: false,
  } as unknown as ReturnType<typeof useGroupUsersAddMutation>);
  return { mutate };
};

describe("AddGroupUsersModal", () => {
  it("lists active users with their email and name, members disabled", async () => {
    setUp();
    const screen = await render(
      <AddGroupUsersModal isOpen group={group} onClose={vi.fn()} />,
    );
    await expect
      .element(screen.getByRole("dialog", { name: "Agregar usuarios" }))
      .toBeVisible();
    const alice = screen.getByRole("row").filter({ hasText: "alice" });
    await expect.element(alice).toHaveTextContent("alice@example.com");
    await expect.element(alice).toHaveTextContent("ALICE Pérez");
    await expect
      .element(
        screen
          .getByRole("row")
          .filter({ hasText: "bob" })
          .getByRole("checkbox"),
      )
      .toBeDisabled();
    expect(vi.mocked(useUsersListQuery)).toHaveBeenCalledWith({
      params: expect.objectContaining({ is_active: true }) as unknown,
    });
  });

  it("adds the selected users by username and closes once any was added", async () => {
    const { mutate } = setUp();
    const onClose = vi.fn();
    const screen = await render(
      <AddGroupUsersModal isOpen group={group} onClose={onClose} />,
    );
    const submit = screen.getByRole("button", { name: "Agregar" });
    await expect.element(submit).toBeDisabled();

    await screen
      .getByRole("row")
      .filter({ hasText: "alice" })
      .getByRole("checkbox")
      .click();
    await screen
      .getByRole("row")
      .filter({ hasText: "carol" })
      .getByRole("checkbox")
      .click();
    await screen.getByRole("button", { name: "Agregar (2)" }).click();

    expect(mutate).toHaveBeenCalledWith(
      { groupId: "g1", usernames: ["alice", "carol"] },
      expect.anything(),
    );
    const [, { onSuccess }] = mutate.mock.calls[0] as [
      unknown,
      { onSuccess: (result: { succeeded: string[] }) => void },
    ];
    onSuccess({ succeeded: [] });
    expect(onClose).not.toHaveBeenCalled();
    onSuccess({ succeeded: ["alice"] });
    expect(onClose).toHaveBeenCalledOnce();
  });

  it("renders nothing while closed", async () => {
    setUp();
    const screen = await render(
      <AddGroupUsersModal isOpen={false} group={group} onClose={vi.fn()} />,
    );
    expect(screen.container.textContent).toBe("");
  });
});
