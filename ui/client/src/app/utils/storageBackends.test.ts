import { describe, expect, it } from "vitest";

import {
  hiddenFieldsSet,
  missingSettings,
  toSettingsBody,
  toSettingsValues,
} from "./storageBackends";

describe("storageBackends", () => {
  it("sends only the selected backend's non-empty settings, numbers as numbers", () => {
    expect(
      toSettingsBody("xhandler.storage.S3", {
        bucket_name: " files ",
        access_key: "AK",
        secret_key: "",
        querystring_expire: "60",
        location: "/ignored",
      }),
    ).toEqual({
      bucket_name: "files",
      access_key: "AK",
      querystring_expire: 60,
    });
  });

  it("reads a domain's settings as text, without hidden_fields", () => {
    expect(
      toSettingsValues({
        bucket_name: "files",
        querystring_expire: 3600,
        region_name: null,
        hidden_fields: [{ name: "access_key", is_set: true }],
      }),
    ).toEqual({ bucket_name: "files", querystring_expire: "3600" });
  });

  it("asks for required settings, but not for a secret already stored", () => {
    const set = hiddenFieldsSet({
      hidden_fields: [
        { name: "access_key", is_set: true },
        { name: "secret_key", is_set: false },
      ],
    });
    expect(
      missingSettings({
        storageClass: "xhandler.storage.S3",
        values: { bucket_name: "b" },
        set,
      }).map((field) => field.key),
    ).toEqual(["secret_key"]);
    expect(
      missingSettings({
        storageClass: "xhandler.storage.FileSystem",
        values: {},
        set: new Set(),
      }).map((field) => field.key),
    ).toEqual(["location"]);
  });
});
