package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.ConflictException;
import java.io.IOException;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.*;

/** Private local Storage adapter. Never exposes paths or serves files without business authorization. */
@Component
public class PayrollPayslipArchive {
    public static final int MAX_BYTES=4*1024*1024;
    private final String configuredRoot;
    public PayrollPayslipArchive(@Value("${app.payroll.payslip.archive-root:}") String root) { configuredRoot=root; }
    public record Stored(String key,String sha256,long byteSize) {}
    public Stored write(byte[] content) {
        if(!TransactionSynchronizationManager.isActualTransactionActive() || !TransactionSynchronizationManager.isSynchronizationActive())
            throw new IllegalStateException("Payslip Storage needs the publication transaction.");
        if(content.length==0 || content.length>MAX_BYTES) throw unavailable();
        var root=root(); String key=UUID.randomUUID()+".html"; var file=root.resolve(key);
        try(var out=FileChannel.open(file,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) {
                    if(status==STATUS_ROLLED_BACK) try { Files.deleteIfExists(file); }
                    catch(IOException ex) { org.slf4j.LoggerFactory.getLogger(PayrollPayslipArchive.class).error("Unpublished payslip artifact cleanup requires Storage maintenance."); }
                }
            });
            var bytes=ByteBuffer.wrap(content); while(bytes.hasRemaining()) out.write(bytes); out.force(true);
            return new Stored(key,hash(content),content.length);
        } catch(IOException ex) { throw unavailable(); }
    }
    public byte[] read(Stored asset) {
        if(asset.key()==null || !asset.key().matches("[0-9a-f-]{36}\\.html") || asset.byteSize()<1 || asset.byteSize()>MAX_BYTES) throw unavailable();
        var file=root().resolve(asset.key());
        try(var in=FileChannel.open(file,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)) {
            if(in.size()!=asset.byteSize()) throw unavailable();
            var data=ByteBuffer.allocate(Math.toIntExact(asset.byteSize()));
            while(data.hasRemaining()) if(in.read(data)<0) throw unavailable();
            if(in.read(ByteBuffer.allocate(1))!=-1 || !hash(data.array()).equalsIgnoreCase(asset.sha256())) throw unavailable();
            return data.array();
        } catch(IOException ex) { throw unavailable(); }
    }
    private Path root() {
        if(configuredRoot.isBlank()) throw unavailable();
        try {
            var root=Path.of(configuredRoot).toAbsolutePath().normalize();
            for(var part=root;part!=null;part=part.getParent()) if(Files.isSymbolicLink(part)) throw unavailable();
            if(!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS)) throw unavailable();
            return root.toRealPath(LinkOption.NOFOLLOW_LINKS);
        } catch(IOException | InvalidPathException ex) { throw unavailable(); }
    }
    private static String hash(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch(NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
    private static ConflictException unavailable() { return new ConflictException("Storage phiếu lương chưa sẵn sàng hoặc tài liệu không còn đúng phiên bản/toàn vẹn."); }
}
