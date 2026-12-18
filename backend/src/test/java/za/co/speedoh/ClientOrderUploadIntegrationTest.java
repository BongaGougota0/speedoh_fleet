package za.co.speedoh;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.FileSystemUtils;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@AutoConfigureMockMvc
@Transactional
class ClientOrderUploadIntegrationTest extends AbstractIntegrationTest {

    private static final Path UPLOAD_DIR = Path.of("target", "test-uploads", "client-order-upload-it");
    private static final String PUBLIC_BASE_URL = "http://localhost:9000";

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void uploadProperties(DynamicPropertyRegistry registry) {
        registry.add("app.uploads.dir", () -> UPLOAD_DIR.toAbsolutePath().toString());
        registry.add("app.uploads.public-base-url", () -> PUBLIC_BASE_URL);
    }

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbcTemplate;
    private String customerAuthorization;

    @Autowired
    ClientOrderUploadIntegrationTest(MockMvc mockMvc,
                                     ObjectMapper objectMapper,
                                     JdbcTemplate jdbcTemplate) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
        this.jdbcTemplate = jdbcTemplate;
    }

    @BeforeEach
    void setUp() throws Exception {
        FileSystemUtils.deleteRecursively(UPLOAD_DIR);
        var token = AuthTestSupport.loginAsCustomer(mockMvc, objectMapper);
        customerAuthorization = AuthTestSupport.bearer(token);
    }

    @AfterEach
    void cleanupUploadDirectory() throws IOException {
        FileSystemUtils.deleteRecursively(UPLOAD_DIR);
    }

    @Test
    void uploadJpegPngWebpStoresFilesAndReturnsAbsoluteUrls() throws Exception {
        var jpegBytes = new byte[]{1, 2, 3, 4};
        var pngBytes = new byte[]{5, 6, 7};
        var webpBytes = new byte[]{8, 9, 10, 11, 12};
        var images = List.of(
                new MockMultipartFile("images", "photo.jpg", MediaType.IMAGE_JPEG_VALUE, jpegBytes),
                new MockMultipartFile("images", "scan.png", MediaType.IMAGE_PNG_VALUE, pngBytes),
                new MockMultipartFile("images", "capture.webp", "image/webp", webpBytes)
        );

        var result = mockMvc.perform(multipartCreate(validOrderPayload(), images, customerAuthorization))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();
        var json = objectMapper.readTree(result.getResponse().getContentAsString());
        var orderId = json.get("id").asLong();
        var prefix = PUBLIC_BASE_URL + "/uploads/orders/" + orderId + "/";
        var urls = StreamSupport.stream(json.get("images").spliterator(), false)
                .map(JsonNode::asText)
                .toList();
        assertThat(urls).hasSize(3);
        assertThat(urls.get(0)).matches(Pattern.quote(prefix) + "[0-9a-f\\-]{36}\\.jpg");
        assertThat(urls.get(1)).matches(Pattern.quote(prefix) + "[0-9a-f\\-]{36}\\.png");
        assertThat(urls.get(2)).matches(Pattern.quote(prefix) + "[0-9a-f\\-]{36}\\.webp");

        var orderDirectory = UPLOAD_DIR.toAbsolutePath()
                .normalize()
                .resolve("orders")
                .resolve(String.valueOf(orderId));
        assertThat(Files.isDirectory(orderDirectory)).isTrue();
        var fileNames = urls.stream()
                .map(url -> url.substring(url.lastIndexOf('/') + 1))
                .toList();
        assertThat(Files.readAllBytes(orderDirectory.resolve(fileNames.get(0)))).isEqualTo(jpegBytes);
        assertThat(Files.readAllBytes(orderDirectory.resolve(fileNames.get(1)))).isEqualTo(pngBytes);
        assertThat(Files.readAllBytes(orderDirectory.resolve(fileNames.get(2)))).isEqualTo(webpBytes);

        var imageRows = jdbcTemplate.queryForList(
                "SELECT order_id, file_name, url, content_type, size_bytes, created_at, updated_at "
                        + "FROM order_images WHERE order_id = ? ORDER BY id",
                orderId
        );
        assertThat(imageRows).hasSize(3);
        assertThat(imageRows)
                .allSatisfy(row -> {
                    assertThat(((Number) row.get("order_id")).longValue()).isEqualTo(orderId);
                    assertThat(row.get("created_at")).isNotNull();
                    assertThat(row.get("updated_at")).isNotNull();
                });
        assertThat(imageRows.get(0).get("file_name")).isEqualTo(fileNames.get(0));
        assertThat(imageRows.get(0).get("url")).isEqualTo(urls.get(0));
        assertThat(imageRows.get(0).get("content_type")).isEqualTo("image/jpeg");
        assertThat(((Number) imageRows.get(0).get("size_bytes")).longValue())
                .isEqualTo(jpegBytes.length);
        assertThat(imageRows.get(1).get("content_type")).isEqualTo("image/png");
        assertThat(((Number) imageRows.get(1).get("size_bytes")).longValue())
                .isEqualTo(pngBytes.length);
        assertThat(imageRows.get(2).get("content_type")).isEqualTo("image/webp");
        assertThat(((Number) imageRows.get(2).get("size_bytes")).longValue())
                .isEqualTo(webpBytes.length);

        var clientDetailResult = mockMvc.perform(get("/api/client/orders/{id}", orderId)
                        .header(HttpHeaders.AUTHORIZATION, customerAuthorization))
                .andExpect(status().isOk())
                .andReturn();
        var clientDetail = objectMapper.readTree(clientDetailResult.getResponse().getContentAsString());
        assertThat(StreamSupport.stream(clientDetail.get("images").spliterator(), false)
                .map(JsonNode::asText)
                .toList())
                .containsExactlyElementsOf(urls);

        var adminToken = AuthTestSupport.loginAsAdmin(mockMvc, objectMapper);
        var adminDetailResult = mockMvc.perform(get("/api/orders/{id}", orderId)
                        .header(HttpHeaders.AUTHORIZATION, AuthTestSupport.bearer(adminToken)))
                .andExpect(status().isOk())
                .andReturn();
        var adminDetail = objectMapper.readTree(adminDetailResult.getResponse().getContentAsString());
        assertThat(StreamSupport.stream(adminDetail.get("images").spliterator(), false)
                .map(JsonNode::asText)
                .toList())
                .containsExactlyElementsOf(urls);

        for (var index = 0; index < urls.size(); index++) {
            var url = urls.get(index);
            var path = URI.create(url).getPath();
            var expectedBytes = switch (index) {
                case 0 -> jpegBytes;
                case 1 -> pngBytes;
                default -> webpBytes;
            };
            mockMvc.perform(get(path))
                    .andExpect(status().isOk())
                    .andExpect(content().bytes(expectedBytes));
        }
    }

    @Test
    void uploadAllowsFiveImagesAndRejectsSix() throws Exception {
        var fiveImages = List.of(
                imageFile("a.jpg", "image/jpeg", new byte[]{1}),
                imageFile("b.png", "image/png", new byte[]{2}),
                imageFile("c.webp", "image/webp", new byte[]{3}),
                imageFile("d.jpg", "image/jpeg", new byte[]{4}),
                imageFile("e.jpg", "image/jpeg", new byte[]{5})
        );
        var result = mockMvc.perform(multipartCreate(validOrderPayload(), fiveImages, customerAuthorization))
                .andExpect(status().isCreated())
                .andReturn();
        var json = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(json.get("images").size()).isEqualTo(5);
        var orderId = json.get("id").asLong();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM order_images WHERE order_id = ?",
                Integer.class,
                orderId
        )).isEqualTo(5);

        var ordersBefore = countRows("orders");
        var imagesBefore = countRows("order_images");
        var filesBefore = filesInUploadDirectory().size();

        var sixImages = List.of(
                imageFile("a.jpg", "image/jpeg", new byte[]{1}),
                imageFile("b.png", "image/png", new byte[]{2}),
                imageFile("c.webp", "image/webp", new byte[]{3}),
                imageFile("d.jpg", "image/jpeg", new byte[]{4}),
                imageFile("e.jpg", "image/jpeg", new byte[]{5}),
                imageFile("f.jpg", "image/jpeg", new byte[]{6})
        );
        var rejectedResult = mockMvc.perform(
                        multipartCreate(validOrderPayload(), sixImages, customerAuthorization))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("At most 5 images are allowed"))
                .andReturn();
        assertNoInternals(rejectedResult.getResponse().getContentAsString());
        assertThat(countRows("orders")).isEqualTo(ordersBefore);
        assertThat(countRows("order_images")).isEqualTo(imagesBefore);
        assertThat(filesInUploadDirectory()).hasSize(filesBefore);
    }

    @Test
    void uploadRejectsUnsupportedTypesWithoutArtifacts() throws Exception {
        var ordersBefore = countRows("orders");
        var imageRowsBefore = countRows("order_images");

        for (var contentType : List.of("image/gif", "text/plain", "image/jpg")) {
            var file = new MockMultipartFile(
                    "images",
                    "file.bin",
                    contentType,
                    new byte[]{1, 2, 3}
            );
            var result = mockMvc.perform(
                            multipartCreate(validOrderPayload(), List.of(file), customerAuthorization))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.title").value("Bad Request"))
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.detail").value(
                            "Unsupported image type. Allowed types: image/jpeg, image/png, image/webp"
                    ))
                    .andReturn();
            assertNoInternals(result.getResponse().getContentAsString());
        }

        var validFirst = imageFile("valid.jpg", "image/jpeg", new byte[]{1, 2});
        var invalidSecond = imageFile("invalid.gif", "image/gif", new byte[]{3, 4});
        mockMvc.perform(multipartCreate(
                        validOrderPayload(),
                        List.of(validFirst, invalidSecond),
                        customerAuthorization))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(
                        "Unsupported image type. Allowed types: image/jpeg, image/png, image/webp"
                ));

        assertThat(countRows("orders")).isEqualTo(ordersBefore);
        assertThat(countRows("order_images")).isEqualTo(imageRowsBefore);
        assertThat(filesInUploadDirectory()).isEmpty();
    }

    @Test
    void uploadRejectsEmptyFileWithoutArtifacts() throws Exception {
        var ordersBefore = countRows("orders");
        var file = new MockMultipartFile("images", "empty.png", "image/png", new byte[0]);
        mockMvc.perform(multipartCreate(validOrderPayload(), List.of(file), customerAuthorization))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Image file must not be empty"));

        assertThat(countRows("orders")).isEqualTo(ordersBefore);
        assertThat(countRows("order_images")).isZero();
        assertThat(filesInUploadDirectory()).isEmpty();
    }

    @Test
    void uploadRejectsOversizedFileAndAcceptsExactLimit() throws Exception {
        var limit = 5 * 1024 * 1024;
        var ordersBefore = countRows("orders");
        var oversized = new MockMultipartFile(
                "images",
                "big.jpg",
                "image/jpeg",
                new byte[limit + 1]
        );
        var oversizedResult = mockMvc.perform(
                        multipartCreate(validOrderPayload(), List.of(oversized), customerAuthorization))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Payload Too Large"))
                .andExpect(jsonPath("$.status").value(413))
                .andExpect(jsonPath("$.detail").value("Upload exceeds the allowed size"))
                .andReturn();
        assertNoInternals(oversizedResult.getResponse().getContentAsString());
        assertThat(countRows("orders")).isEqualTo(ordersBefore);
        assertThat(filesInUploadDirectory()).isEmpty();

        var exactLimit = new MockMultipartFile(
                "images",
                "exact.jpg",
                "image/jpeg",
                new byte[limit]
        );
        var acceptedResult = mockMvc.perform(
                        multipartCreate(validOrderPayload(), List.of(exactLimit), customerAuthorization))
                .andExpect(status().isCreated())
                .andReturn();
        var json = objectMapper.readTree(acceptedResult.getResponse().getContentAsString());
        assertThat(json.get("images").size()).isEqualTo(1);
        var orderId = json.get("id").asLong();
        var fileName = json.get("images").get(0).asText()
                .substring(json.get("images").get(0).asText().lastIndexOf('/') + 1);
        var storedSize = jdbcTemplate.queryForObject(
                "SELECT size_bytes FROM order_images WHERE order_id = ? AND file_name = ?",
                Long.class,
                orderId,
                fileName
        );
        assertThat(storedSize).isEqualTo((long) limit);
        var filePath = UPLOAD_DIR.toAbsolutePath()
                .normalize()
                .resolve("orders")
                .resolve(String.valueOf(orderId))
                .resolve(fileName);
        assertThat(Files.size(filePath)).isEqualTo((long) limit);
    }

    @Test
    void uploadIgnoresClientFilenameAndPreventsPathTraversal() throws Exception {
        var bytes = new byte[]{1, 2, 3, 4};
        var file = new MockMultipartFile("images", "../../evil.jpg", "image/jpeg", bytes);

        var result = mockMvc.perform(multipartCreate(validOrderPayload(), List.of(file), customerAuthorization))
                .andExpect(status().isCreated())
                .andReturn();
        var json = objectMapper.readTree(result.getResponse().getContentAsString());
        var orderId = json.get("id").asLong();
        var url = json.get("images").get(0).asText();
        var fileName = url.substring(url.lastIndexOf('/') + 1);
        assertThat(fileName).matches("[0-9a-f\\-]{36}\\.jpg");
        assertThat(fileName).doesNotContain("evil");
        assertThat(url).doesNotContain("evil");

        var stored = jdbcTemplate.queryForMap(
                "SELECT file_name, url FROM order_images WHERE order_id = ?",
                orderId
        );
        assertThat(stored.get("file_name")).isEqualTo(fileName);
        assertThat(stored.get("url")).isEqualTo(url);

        var uploadRoot = UPLOAD_DIR.toAbsolutePath()
                .normalize();
        var orderDirectory = uploadRoot.resolve("orders")
                .resolve(String.valueOf(orderId));
        assertThat(Files.exists(uploadRoot.resolve("evil.jpg"))).isFalse();
        assertThat(Files.exists(uploadRoot.resolve("orders").resolve("evil.jpg"))).isFalse();
        assertThat(Files.exists(orderDirectory.resolve("evil.jpg"))).isFalse();
        assertThat(filesInUploadDirectory()).hasSize(1);
        assertThat(filesInUploadDirectory().get(0))
                .isEqualTo(orderDirectory.resolve(fileName));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void uploadSecondFileFailureRollsBackOrderAndCleansUpFiles() throws Exception {
        var validFirst = imageFile("first.jpg", "image/jpeg", new byte[]{1, 2, 3});
        var failingSecond = new ThrowingUploadFile();
        var result = mockMvc.perform(multipartCreate(
                        validOrderPayload(),
                        List.of(validFirst, failingSecond),
                        customerAuthorization))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Internal Server Error"))
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred"))
                .andReturn();
        assertNoInternals(result.getResponse().getContentAsString());

        assertThat(countRows("orders")).isEqualTo(5);
        assertThat(countRows("order_stops")).isEqualTo(10);
        assertThat(countRows("delivery_addresses")).isEqualTo(8);
        assertThat(countRows("order_images")).isZero();
        assertThat(filesInUploadDirectory()).isEmpty();
    }

    @Test
    void uploadMissingOrderPartIsRejected() throws Exception {
        var ordersBefore = countRows("orders");
        var image = imageFile("photo.jpg", "image/jpeg", new byte[]{1, 2, 3});
        mockMvc.perform(multipart("/api/client/orders")
                        .file(image)
                        .header(HttpHeaders.AUTHORIZATION, customerAuthorization))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Malformed or invalid request"));
        assertThat(countRows("orders")).isEqualTo(ordersBefore);
        assertThat(filesInUploadDirectory()).isEmpty();
    }

    @Test
    void uploadEnforcesCustomerRole() throws Exception {
        var ordersBefore = countRows("orders");
        var image = imageFile("photo.jpg", "image/jpeg", new byte[]{1, 2, 3});
        var payload = validOrderPayload();

        mockMvc.perform(multipartCreate(payload, List.of(image), null))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.detail").value("Authentication required"));

        var driverToken = AuthTestSupport.loginAsDriver(mockMvc, objectMapper);
        var adminToken = AuthTestSupport.loginAsAdmin(mockMvc, objectMapper);
        for (var token : List.of(driverToken, adminToken)) {
            mockMvc.perform(multipartCreate(
                            payload,
                            List.of(image),
                            AuthTestSupport.bearer(token)))
                    .andExpect(status().isForbidden())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.title").value("Forbidden"))
                    .andExpect(jsonPath("$.status").value(403))
                    .andExpect(jsonPath("$.detail").value("Access denied"));
        }

        assertThat(countRows("orders")).isEqualTo(ordersBefore);
        assertThat(filesInUploadDirectory()).isEmpty();
    }

    private MockMultipartHttpServletRequestBuilder multipartCreate(Map<String, Object> payload,
                                                                   List<? extends MockMultipartFile> images,
                                                                   String authorization) throws Exception {
        var orderPart = new MockMultipartFile(
                "order",
                "",
                MediaType.APPLICATION_JSON_VALUE,
                objectMapper.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8)
        );
        var builder = multipart("/api/client/orders").file(orderPart);
        for (var image : images) {
            builder.file(image);
        }
        if (Objects.nonNull(authorization)) {
            builder.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        return builder;
    }

    private MockMultipartFile imageFile(String filename, String contentType, byte[] bytes) {
        return new MockMultipartFile("images", filename, contentType, bytes);
    }

    private int countRows(String table) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private List<Path> filesInUploadDirectory() throws IOException {
        var root = UPLOAD_DIR.toAbsolutePath()
                .normalize();
        if (!Files.exists(root)) {
            return List.of();
        }
        try (var paths = Files.walk(root)) {
            return paths.filter(Files::isRegularFile)
                    .sorted()
                    .toList();
        }
    }

    private void assertNoInternals(String body) {
        assertThat(body)
                .doesNotContain("Exception")
                .doesNotContain("java.")
                .doesNotContain("org.springframework")
                .doesNotContain("za.co.speedoh")
                .doesNotContain("SQL")
                .doesNotContain("select ")
                .doesNotContain("insert ")
                .doesNotContain("stack");
    }

    private static Map<String, Object> validOrderPayload() {
        var payload = new HashMap<String, Object>();
        payload.put("packageTypeId", 2L);
        payload.put("deliveryZoneId", 1L);
        payload.put("weight", new BigDecimal("5.50"));
        payload.put("pickupDate", LocalDate.now().toString());
        payload.put("pickupTime", "09:00");
        payload.put("pickupContactName", "Sender Name");
        payload.put("pickupPhone", "+27831234567");
        payload.put("pickupAddress", "1 Pickup Street, Johannesburg");
        payload.put("pickupNote", "Pickup note");
        payload.put("deliveryContactName", "Receiver Name");
        payload.put("deliveryPhone", "+27831234568");
        payload.put("deliveryAddress", "2 Delivery Road, Johannesburg");
        payload.put("deliveryNote", "Delivery note");
        payload.put("note", "Order note");
        return payload;
    }

    private static final class ThrowingUploadFile extends MockMultipartFile {

        ThrowingUploadFile() {
            super("images", "broken.png", "image/png", new byte[]{9, 8, 7, 6});
        }

        @Override
        public byte[] getBytes() throws IOException {
            throw new IOException("Simulated read failure");
        }

        @Override
        public InputStream getInputStream() throws IOException {
            throw new IOException("Simulated read failure");
        }
    }
}
