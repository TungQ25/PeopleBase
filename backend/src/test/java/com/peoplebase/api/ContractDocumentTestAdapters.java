package com.peoplebase.api;

import com.peoplebase.api.contract.document.ContractDocumentStorage;
import com.peoplebase.api.contract.document.ContractDocumentScanner;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Business test fixture only. Deliberately not a PDF parser or malware scanner; never packaged at runtime. */
@TestConfiguration(proxyBeanMethods=false)
class ContractDocumentTestAdapters {
    /** Explicit test harness entry point; this class is absent from the runtime artifact. */
    public static void main(String[] args) {
        org.springframework.boot.SpringApplication.run(new Class<?>[]{PeoplebaseApiApplication.class,ContractDocumentTestAdapters.class},args);
    }
    @Bean Store documentTestStore() { return new Store(); }
    @Bean Scanner documentTestScanner() { return new Scanner(); }
    static String hash(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch(Exception e) { throw new IllegalStateException(e); }
    }
    static class Store implements ContractDocumentStorage {
        final Map<String,byte[]> objects=new ConcurrentHashMap<>();
        boolean available=true, corrupt=false;
        int discarded;
        public boolean ready() { return available; }
        public String writeImmutable(byte[] bytes,String hash) {
            String key="test-only/"+UUID.randomUUID();objects.put(key,bytes.clone());return key;
        }
        public byte[] read(String key,int limit) {
            byte[] b=objects.get(key);
            if (b == null || b.length>limit) return null;
            return corrupt ? new byte[]{1} : b.clone();
        }
        public void discardUnreferenced(String key) { objects.remove(key);discarded++; }
        void reset() { objects.clear();available=true;corrupt=false;discarded=0; }
    }
    static class Scanner implements ContractDocumentScanner {
        boolean available=true, wrongDigest=false;
        Verdict verdict=Verdict.CLEAN;
        Runnable afterInspect=()->{};
        public boolean ready() { return available; }
        public Report inspect(byte[] bytes) { afterInspect.run(); return new Report(verdict,wrongDigest ? "wrong" : hash(bytes),"TEST-ONLY"); }
        void reset() {available=true;wrongDigest=false;verdict=Verdict.CLEAN;afterInspect=()->{};}
    }
}
