import type React from "react";
import { useState } from "react";

import {
  Button,
  Flex,
  FlexItem,
  HelperText,
  HelperTextItem,
  Label,
  LabelGroup,
  TextInput,
} from "@patternfly/react-core";
import UserIcon from "@patternfly/react-icons/dist/esm/icons/user-icon";
import UsersIcon from "@patternfly/react-icons/dist/esm/icons/users-icon";

import type { PrincipalsView } from "@app/client/xhandler";
import { getMutationErrorMessage } from "@app/utils/apiError";

interface IPrincipalLookupProps {
  id: string;
  /** Looks `q` up exactly: users by username or email, groups by name. */
  lookup: (q: string) => Promise<PrincipalsView>;
  users: string[];
  groups: string[];
  onChange: (value: { users: string[]; groups: string[] }) => void;
}

const unique = (values: string[]) => [...new Set(values)];

/**
 * Adds users and groups by an exact name: type it, press Enter or "Buscar", and what matches
 * becomes a chip; nothing is listed, so nobody browses the platform's users from a domain.
 */
export const PrincipalLookup: React.FC<IPrincipalLookupProps> = ({
  id,
  lookup,
  users,
  groups,
  onChange,
}) => {
  const [term, setTerm] = useState("");
  const [isSearching, setIsSearching] = useState(false);
  const [message, setMessage] = useState<string | null>(null);

  const search = async () => {
    const q = term.trim();
    if (!q || isSearching) return;
    setIsSearching(true);
    setMessage(null);
    try {
      const found = await lookup(q);
      if (found.users.length + found.groups.length === 0) {
        setMessage(`No se encontró ningún usuario ni grupo «${q}».`);
        return;
      }
      onChange({
        users: unique([...users, ...found.users.map((user) => user.username)]),
        groups: unique([...groups, ...found.groups.map((group) => group.name)]),
      });
      setTerm("");
    } catch (error) {
      const { title, description } = getMutationErrorMessage({
        error,
        fallback: "No se pudo buscar",
      });
      setMessage(description ? `${title}: ${description}` : title);
    } finally {
      setIsSearching(false);
    }
  };

  return (
    <>
      <Flex spaceItems={{ default: "spaceItemsSm" }}>
        <FlexItem grow={{ default: "grow" }}>
          <TextInput
            id={id}
            aria-label="Usuario, correo o grupo"
            placeholder="Usuario, correo o nombre del grupo, exacto"
            value={term}
            onChange={(_event, next) => setTerm(next)}
            onKeyDown={(event) => {
              if (event.key === "Enter") {
                event.preventDefault();
                void search();
              }
            }}
          />
        </FlexItem>
        <FlexItem>
          <Button
            variant="secondary"
            onClick={() => void search()}
            isLoading={isSearching}
            isDisabled={!term.trim() || isSearching}
          >
            Buscar
          </Button>
        </FlexItem>
      </Flex>
      {message ? (
        <HelperText>
          <HelperTextItem variant="warning">{message}</HelperTextItem>
        </HelperText>
      ) : null}
      {users.length + groups.length > 0 ? (
        <LabelGroup aria-label="Usuarios y grupos elegidos" numLabels={10}>
          {users.map((username) => (
            <Label
              key={`user-${username}`}
              icon={<UserIcon />}
              onClose={() =>
                onChange({
                  users: users.filter((item) => item !== username),
                  groups,
                })
              }
              closeBtnAriaLabel={`Quitar a ${username}`}
            >
              {username}
            </Label>
          ))}
          {groups.map((name) => (
            <Label
              key={`group-${name}`}
              icon={<UsersIcon />}
              color="purple"
              onClose={() =>
                onChange({
                  users,
                  groups: groups.filter((item) => item !== name),
                })
              }
              closeBtnAriaLabel={`Quitar el grupo ${name}`}
            >
              {name}
            </Label>
          ))}
        </LabelGroup>
      ) : null}
    </>
  );
};
