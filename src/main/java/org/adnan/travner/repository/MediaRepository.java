package org.adnan.travner.repository;

import org.adnan.travner.entry.MediaEntry;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface MediaRepository extends MongoRepository<MediaEntry, ObjectId> {

    List<MediaEntry> findByPostId(ObjectId postId);

    List<MediaEntry> findByUploader_Id(ObjectId uploaderId);

    void deleteByPostId(ObjectId postId);

    List<MediaEntry> findByEntityId(String entityId);

    List<MediaEntry> findByEntityIdAndType(String entityId, String type);

    Optional<MediaEntry> findByFilename(String filename);

    Optional<MediaEntry> findFirstByUrl(String url);
}
