package io.github.projectopenubl.xhandler.files;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;

/** The app's file store: each domain's files on its own storage, or the installation's (DomainStores). */
public class FileStoreProducer {

    @Produces
    @ApplicationScoped
    FileStore fileStore(DomainStores stores) {
        return new RoutingFileStore(stores);
    }
}
