import { describe, expect, it } from "vitest";
import { render } from "vitest-browser-react";

import { TaskStateLabel } from "./TaskStateLabel";

describe("TaskStateLabel", () => {
  it("shows a known state in Spanish", async () => {
    const screen = await render(<TaskStateLabel state="failed" />);
    await expect.element(screen.getByText("Fallida")).toBeVisible();
  });

  it("shows a state it doesn't know as the server returned it", async () => {
    const screen = await render(<TaskStateLabel state="lost" />);
    await expect.element(screen.getByText("lost")).toBeVisible();
  });
});
