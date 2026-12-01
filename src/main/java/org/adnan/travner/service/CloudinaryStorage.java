package org.adnan.travner.service;

import com.cloudinary.Cloudinary;
import com.cloudinary.Transformation;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Cloudinary-backed file storage. Enabled when CLOUDINARY_URL is set; callers
 * fall back to GridFS otherwise, so local development needs no account.
 *
 * Public images (posts, products, profiles) use the "upload" delivery type and
 * are served straight from Cloudinary's CDN. Chat attachments use the "private"
 * type: they have no public URL and are fetched by the backend with a
 * short-lived signed download link after it has checked membership.
 */
@Component
@Slf4j
public class CloudinaryStorage {

    /** Largest edge kept for public images; larger uploads are scaled down. */
    static final int MAX_IMAGE_EDGE = 2048;
    private static final long PRIVATE_LINK_TTL_SECONDS = 300;

    /** Where an object lives in Cloudinary; enough to deliver or delete it. */
    public record StoredObject(String publicId, String resourceType, String deliveryType, String format, String url) {
    }

    private final Cloudinary cloudinary;
    private final String folder;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public CloudinaryStorage(@Value("${app.storage.cloudinary-url:}") String cloudinaryUrl,
                             @Value("${app.storage.cloudinary-folder:travner}") String folder) {
        this.cloudinary = cloudinaryUrl == null || cloudinaryUrl.isBlank() ? null : new Cloudinary(cloudinaryUrl.trim());
        this.folder = folder == null || folder.isBlank() ? "travner" : folder.trim();
        if (cloudinary != null) {
            cloudinary.config.secure = true;
            log.info("File storage: Cloudinary (cloud {}, folder {})", cloudinary.config.cloudName, this.folder);
        } else {
            log.info("File storage: MongoDB GridFS (CLOUDINARY_URL not set)");
        }
    }

    public boolean isEnabled() {
        return cloudinary != null;
    }

    /** Stores a public image under {folder}/{area}/{id}; the returned URL is CDN-optimized. */
    public StoredObject uploadPublicImage(byte[] bytes, String area, String id) {
        Map<String, Object> options = baseOptions(area, id, "image", "upload");
        options.put("transformation", new Transformation<>().width(MAX_IMAGE_EDGE).height(MAX_IMAGE_EDGE).crop("limit"));
        Map<?, ?> result = upload(bytes, options);
        String publicId = (String) result.get("public_id");
        String url = cloudinary.url().secure(true).resourceType("image").type("upload")
                .version(result.get("version"))
                .transformation(new Transformation<>().fetchFormat("auto").quality("auto"))
                .generate(publicId);
        return new StoredObject(publicId, "image", "upload", (String) result.get("format"), url);
    }

    /** Stores a file that only the backend can read back (see {@link #openPrivate}). */
    public StoredObject uploadPrivate(byte[] bytes, String area, String id, String contentType, String extension) {
        String resourceType = contentType != null && contentType.startsWith("image/") ? "image" : "raw";
        // Raw files keep their extension in the public ID; Cloudinary drops it otherwise.
        String publicName = "raw".equals(resourceType) && extension != null && !extension.isBlank()
                ? id + "." + extension : id;
        Map<?, ?> result = upload(bytes, baseOptions(area, publicName, resourceType, "private"));
        return new StoredObject((String) result.get("public_id"), resourceType, "private",
                (String) result.get("format"), null);
    }

    /** Streams a private object through a signed link that expires in a few minutes. */
    public InputStream openPrivate(String publicId, String resourceType, String format) {
        try {
            Map<String, Object> options = new HashMap<>();
            options.put("resource_type", resourceType);
            options.put("type", "private");
            options.put("expires_at", Instant.now().getEpochSecond() + PRIVATE_LINK_TTL_SECONDS);
            String link = cloudinary.privateDownload(publicId, format == null ? "" : format, options);
            HttpResponse<InputStream> response = http.send(
                    HttpRequest.newBuilder(URI.create(link)).timeout(Duration.ofSeconds(60)).GET().build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                response.body().close();
                throw new IOException("Cloudinary download returned " + response.statusCode());
            }
            return response.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while downloading from Cloudinary", e);
        } catch (Exception e) {
            throw new IllegalStateException("Unable to read file from Cloudinary", e);
        }
    }

    /** Removes an object; a missing object counts as deleted. */
    public void delete(String publicId, String resourceType, String deliveryType) {
        Map<String, Object> options = new HashMap<>();
        options.put("resource_type", resourceType);
        options.put("type", deliveryType);
        options.put("invalidate", true);
        try {
            Map<?, ?> result = cloudinary.uploader().destroy(publicId, options);
            Object outcome = result.get("result");
            if (!"ok".equals(outcome) && !"not found".equals(outcome)) {
                throw new IllegalStateException("Cloudinary refused to delete " + publicId + ": " + outcome);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Unable to delete file from Cloudinary", e);
        }
    }

    private Map<String, Object> baseOptions(String area, String publicName, String resourceType, String type) {
        Map<String, Object> options = new HashMap<>();
        options.put("public_id", publicName);
        options.put("asset_folder", folder + "/" + area);
        options.put("folder", folder + "/" + area);
        options.put("resource_type", resourceType);
        options.put("type", type);
        options.put("overwrite", false);
        options.put("unique_filename", false);
        return options;
    }

    private Map<?, ?> upload(byte[] bytes, Map<String, Object> options) {
        try {
            return cloudinary.uploader().upload(bytes, options);
        } catch (IOException e) {
            throw new UncheckedIOException("Unable to upload file to Cloudinary", e);
        } catch (RuntimeException e) {
            throw new IllegalStateException("Unable to upload file to Cloudinary: " + e.getMessage(), e);
        }
    }
}
