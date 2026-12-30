package com.catalog_service.demo.catalog.model;

import org.springframework.data.domain.Persistable;

import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Transient;

/**
 * Base for entities whose key is assigned by the caller (business IDs and composite keys).
 *
 * <p>Spring Data treats an entity with a non-null id as existing and merges it, so saving a new
 * row under an ID that is already taken would silently overwrite that row. Reporting a freshly
 * constructed entity as new makes {@code save} persist it instead, so the primary key constraint
 * rejects a duplicate ID. Loaded or persisted entities are not new, so later saves update them.
 */
@MappedSuperclass
public abstract class AssignedIdEntity<ID> implements Persistable<ID> {

    @Transient
    private boolean isNew = true;

    @Override
    public boolean isNew() {
        return isNew;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }
}
