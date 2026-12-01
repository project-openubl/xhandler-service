import type React from "react";
import { useId, useState } from "react";

import {
  Button,
  Content,
  ContentVariants,
  Flex,
  FlexItem,
  FormGroup,
  FormHelperText,
  HelperText,
  HelperTextItem,
  Label,
  LabelGroup,
  TextInput,
} from "@patternfly/react-core";

import { labelError } from "@app/utils/domainSchema";

interface ILabelsEditorProps {
  labels: Record<string, string>;
  onChange: (labels: Record<string, string>) => void;
  isDisabled?: boolean;
}

/** `clave=valor` or `clave` (an empty value), as pulp-ui-2's add-label field. */
const parseLabel = (text: string): { key: string; value: string } => {
  const at = text.indexOf("=");
  return at < 0
    ? { key: text.trim(), value: "" }
    : { key: text.slice(0, at).trim(), value: text.slice(at + 1).trim() };
};

/**
 * Controlled editor of a resource's labels (pulpcore's pulp_labels): removable chips and a
 * `clave=valor` field, checked with the API's rules. The caller keeps and saves the labels.
 */
export const LabelsEditor: React.FC<ILabelsEditorProps> = ({
  labels,
  onChange,
  isDisabled,
}) => {
  const id = useId();
  const [text, setText] = useState("");
  const [error, setError] = useState<string | null>(null);
  const entries = Object.entries(labels);

  const add = () => {
    const { key, value } = parseLabel(text);
    if (!key) {
      setError("Escribe la etiqueta como clave=valor");
      return;
    }
    const problem = labelError({ key, value });
    if (problem) {
      setError(problem);
      return;
    }
    onChange({ ...labels, [key]: value });
    setText("");
    setError(null);
  };

  return (
    <FormGroup label="Etiquetas" fieldId={id}>
      {entries.length > 0 ? (
        <LabelGroup numLabels={10} aria-label="Etiquetas">
          {entries.map(([key, value]) => (
            <Label
              key={key}
              isCompact
              onClose={
                isDisabled
                  ? undefined
                  : () => {
                      const { [key]: _removed, ...rest } = labels;
                      onChange(rest);
                    }
              }
              closeBtnAriaLabel={`Quitar la etiqueta ${key}`}
            >
              {value ? `${key}=${value}` : key}
            </Label>
          ))}
        </LabelGroup>
      ) : (
        <Content component={ContentVariants.small}>Sin etiquetas.</Content>
      )}
      <Flex
        spaceItems={{ default: "spaceItemsSm" }}
        alignItems={{ default: "alignItemsFlexStart" }}
      >
        <FlexItem grow={{ default: "grow" }}>
          <TextInput
            id={id}
            aria-label="Nueva etiqueta"
            placeholder="clave=valor"
            value={text}
            isDisabled={isDisabled}
            validated={error ? "error" : "default"}
            onChange={(_event, value) => {
              setText(value);
              setError(null);
            }}
            onKeyDown={(event) => {
              // Enter adds the label instead of submitting the surrounding form
              if (event.key === "Enter") {
                event.preventDefault();
                add();
              }
            }}
          />
        </FlexItem>
        <FlexItem>
          <Button variant="secondary" onClick={add} isDisabled={isDisabled}>
            Agregar etiqueta
          </Button>
        </FlexItem>
      </Flex>
      <FormHelperText>
        <HelperText>
          <HelperTextItem variant={error ? "error" : "default"}>
            {error ??
              "Letras, números, guiones bajos, espacios, guiones y puntos en la clave; el valor sin paréntesis."}
          </HelperTextItem>
        </HelperText>
      </FormHelperText>
    </FormGroup>
  );
};
