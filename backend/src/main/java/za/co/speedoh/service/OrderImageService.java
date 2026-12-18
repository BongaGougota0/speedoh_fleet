package za.co.speedoh.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.web.servlet.MultipartProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;
import za.co.speedoh.config.UploadProperties;
import za.co.speedoh.entity.Order;
import za.co.speedoh.entity.OrderImage;
import za.co.speedoh.exceptions.InvalidUploadException;
import za.co.speedoh.exceptions.UploadStorageException;
import za.co.speedoh.repository.OrderImageRepository;

import java.io.IOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class OrderImageService {

    private static final Logger log = LoggerFactory.getLogger(OrderImageService.class);

    private static final int MAX_FILES = 5;
    private static final String UNSUPPORTED_TYPE_MESSAGE =
            "Unsupported image type. Allowed types: image/jpeg, image/png, image/webp";
    private static final Map<String, String> EXTENSIONS = Map.of(
            "image/jpeg", "jpg",
            "image/png", "png",
            "image/webp", "webp"
    );

    private final UploadProperties uploadProperties;
    private final OrderImageRepository orderImageRepository;
    private final MultipartProperties multipartProperties;

    public OrderImageService(UploadProperties uploadProperties,
                             OrderImageRepository orderImageRepository,
                             MultipartProperties multipartProperties) {
        this.uploadProperties = uploadProperties;
        this.orderImageRepository = orderImageRepository;
        this.multipartProperties = multipartProperties;
    }

    public void validateUploads(List<MultipartFile> files) {
        var uploads = Objects.isNull(files) ? List.<MultipartFile>of() : files;
        if (uploads.size() > MAX_FILES) {
            throw new InvalidUploadException("At most 5 images are allowed");
        }
        uploads.stream()
                .forEach(this::validateUpload);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<String> store(Long orderId, Order order, List<MultipartFile> files) {
        var uploads = Objects.isNull(files) ? List.<MultipartFile>of() : files;
        if (uploads.isEmpty()) {
            return List.of();
        }
        var orderDirectory = uploadProperties.uploadRoot()
                .resolve("orders")
                .resolve(String.valueOf(orderId))
                .normalize();
        var writtenPaths = new ArrayList<Path>();
        try {
            Files.createDirectories(orderDirectory);
            var storedImages = new ArrayList<OrderImage>();
            var urls = new ArrayList<String>();
            for (var file : uploads) {
                var contentType = normalizeContentType(file.getContentType());
                var fileName = UUID.randomUUID() + "." + EXTENSIONS.get(contentType);
                var target = orderDirectory.resolve(fileName)
                        .normalize();
                if (!target.startsWith(orderDirectory)) {
                    throw new InvalidUploadException("Invalid upload path");
                }
                writtenPaths.add(target);
                Files.write(target, file.getBytes());
                var url = uploadProperties.publicUrl("uploads/orders/" + orderId + "/" + fileName);
                var image = new OrderImage();
                image.setOrder(order);
                image.setFileName(fileName);
                image.setUrl(url);
                image.setContentType(contentType);
                image.setSizeBytes(file.getSize());
                storedImages.add(image);
                urls.add(url);
            }
            orderImageRepository.saveAllAndFlush(storedImages);
            registerRollbackCleanup(orderId, writtenPaths);
            return List.copyOf(urls);
        } catch (IOException ex) {
            cleanupFiles(orderId, writtenPaths);
            throw new UploadStorageException("Failed to store uploaded image", ex);
        } catch (RuntimeException ex) {
            cleanupFiles(orderId, writtenPaths);
            throw ex;
        }
    }

    private void validateUpload(MultipartFile file) {
        if (Objects.isNull(file) || file.isEmpty() || file.getSize() <= 0) {
            throw new InvalidUploadException("Image file must not be empty");
        }
        normalizeContentType(file.getContentType());
        var maxFileSizeBytes = maxFileSizeBytes();
        if (file.getSize() > maxFileSizeBytes) {
            throw new MaxUploadSizeExceededException(maxFileSizeBytes);
        }
    }

    private String normalizeContentType(String contentType) {
        if (Objects.isNull(contentType)) {
            throw new InvalidUploadException(UNSUPPORTED_TYPE_MESSAGE);
        }
        var normalized = contentType.split(";", 2)[0]
                .trim()
                .toLowerCase(Locale.ROOT);
        if (!EXTENSIONS.containsKey(normalized)) {
            throw new InvalidUploadException(UNSUPPORTED_TYPE_MESSAGE);
        }
        return normalized;
    }

    private long maxFileSizeBytes() {
        var maxFileSize = multipartProperties.getMaxFileSize();
        return Objects.isNull(maxFileSize) ? 5L * 1024L * 1024L : maxFileSize.toBytes();
    }

    private void registerRollbackCleanup(Long orderId, List<Path> writtenPaths) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        var paths = List.copyOf(writtenPaths);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != TransactionSynchronization.STATUS_COMMITTED) {
                    cleanupFiles(orderId, paths);
                }
            }
        });
    }

    private void cleanupFiles(Long orderId, List<Path> writtenPaths) {
        var deletedCount = 0;
        for (var path : writtenPaths) {
            try {
                if (Files.deleteIfExists(path)) {
                    deletedCount++;
                }
            } catch (IOException ex) {
                log.warn("Failed to delete uploaded image file {} for order {}", path.getFileName(), orderId);
            }
        }
        writtenPaths.stream()
                .map(Path::getParent)
                .filter(Objects::nonNull)
                .distinct()
                .forEach(this::deleteEmptyDirectory);
        if (deletedCount > 0) {
            log.warn("Deleted {} uploaded image file(s) after failure for order {}", deletedCount, orderId);
        }
    }

    private void deleteEmptyDirectory(Path directory) {
        try {
            Files.deleteIfExists(directory);
        } catch (DirectoryNotEmptyException ex) {
            log.debug("Upload directory for order still contains files: {}", directory.getFileName());
        } catch (IOException ex) {
            log.warn("Failed to delete upload directory {}", directory.getFileName());
        }
    }
}
