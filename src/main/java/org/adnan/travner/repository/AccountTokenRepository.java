package org.adnan.travner.repository;

import org.adnan.travner.entry.AccountToken;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface AccountTokenRepository extends MongoRepository<AccountToken, ObjectId> {

    /** Find-and-delete in one operation; returns the removed token or null. */
    AccountToken deleteByTokenHash(String tokenHash);

    void deleteByUserIdAndPurpose(String userId, AccountToken.Purpose purpose);
}
