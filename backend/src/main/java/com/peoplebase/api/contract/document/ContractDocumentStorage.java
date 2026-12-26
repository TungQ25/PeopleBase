package com.peoplebase.api.contract.document;

/** Private durable immutable objects; no implementation is registered until DB-006/OD-17 integration. */
public interface ContractDocumentStorage {
    boolean ready();

    /** Return only after durable write and independent size/hash verification. Never reuse a key. */
    String writeImmutable(byte[] content, String sha256);

    /** Must enforce the limit while reading, not after allocating an unbounded object. */
    byte[] read(String key, int limit);

    /** Only a newly written, definitely rolled-back object; never delete a committed revision. */
    void discardUnreferenced(String key);
}
