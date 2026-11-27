package io.github.projectopenubl.xhandler.models;

import java.util.UUID;

/** A business object, independent of how it is stored. */
public interface Model {

    UUID getId();

    ModelType getModelType();
}
