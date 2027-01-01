package com.peoplebase.api.contract.document;

/** Shared security adapter must validate PDF structure, active/encrypted/embedded content and malware. */
public interface ContractDocumentScanner {
    boolean ready();
    Report inspect(byte[] content);

    enum Verdict { CLEAN, REJECTED, UNAVAILABLE }
    /** Digest binds a complete inspection to these exact bytes. No permissive runtime fallback. */
    record Report(Verdict verdict, String sha256, String policyVersion) {}
}
