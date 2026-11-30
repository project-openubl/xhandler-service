import type React from "react";
import { useState } from "react";

import {
  Checkbox,
  Content,
  ContentVariants,
  SearchInput,
  Stack,
  StackItem,
} from "@patternfly/react-core";

import type { PermissionView } from "@app/client/xhandler";

interface IPermissionPickerProps {
  id: string;
  /** Every permission a role can hold (`GET /permissions`). */
  permissions: PermissionView[];
  value: string[];
  onChange: (value: string[]) => void;
  isDisabled?: boolean;
}

const SCOPES: { scope: PermissionView["scope"]; title: string }[] = [
  { scope: "domain", title: "En un dominio" },
  { scope: "global", title: "Globales (usuarios, grupos y roles)" },
];

/**
 * Picks a role's permissions from the catalog, grouped by scope and searchable by codename or
 * description (pulp-ui-2 has a free-text input: pulpcore lists no permissions).
 */
export const PermissionPicker: React.FC<IPermissionPickerProps> = ({
  id,
  permissions,
  value,
  onChange,
  isDisabled,
}) => {
  const [search, setSearch] = useState("");
  const query = search.trim().toLowerCase();
  const selected = new Set(value);
  const toggle = (codename: string, isChecked: boolean) =>
    onChange(
      isChecked
        ? [...value, codename]
        : value.filter((item) => item !== codename),
    );

  return (
    <Stack hasGutter>
      <StackItem>
        <SearchInput
          aria-label="Buscar permiso"
          placeholder="Buscar permiso"
          value={search}
          onChange={(_event, next) => setSearch(next)}
          onClear={() => setSearch("")}
        />
      </StackItem>
      <StackItem>
        <Content component={ContentVariants.small}>
          {value.length === 1
            ? "1 permiso elegido"
            : `${value.length} permisos elegidos`}
        </Content>
      </StackItem>
      {SCOPES.map(({ scope, title }) => {
        const shown = permissions.filter(
          (permission) =>
            permission.scope === scope &&
            (!query ||
              permission.codename.toLowerCase().includes(query) ||
              permission.description.toLowerCase().includes(query)),
        );
        if (shown.length === 0) return null;
        return (
          <StackItem key={scope}>
            <Content component={ContentVariants.h4}>{title}</Content>
            {shown.map((permission) => (
              <Checkbox
                key={permission.codename}
                id={`${id}-${permission.codename}`}
                label={permission.codename}
                description={permission.description}
                isChecked={selected.has(permission.codename)}
                isDisabled={isDisabled}
                onChange={(_event, isChecked) =>
                  toggle(permission.codename, isChecked)
                }
              />
            ))}
          </StackItem>
        );
      })}
    </Stack>
  );
};
