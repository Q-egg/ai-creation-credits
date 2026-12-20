import com.aicreationcredits.AiCreationCreditsApplication;
import com.aicreationcredits.client.ImageTaskStorage;
import com.aicreationcredits.client.ProviderRequestFactory;
import com.aicreationcredits.client.QwenImageClient;
import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.entity.ImageFile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.SpringApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

// 由 run-v2.sh 单独编译，不进入项目的 Spring Boot JAR。
@RestController
public class V2IT {
    public static void main(String[] args) {
        SpringApplication.run(new Class<?>[]{AiCreationCreditsApplication.class, V2IT.class}, args);
    }

    @GetMapping("/v2-test")
    public Map<String, String> marker() {
        return Map.of("mode", "zx-v2-test");
    }

    @Bean
    @Primary
    public QwenImageClient inMemoryCloud(ImageGenerationProperties properties, ObjectMapper json,
                                         ProviderRequestFactory factory) {
        return new QwenImageClient(properties, json, factory) {
            // 同一条任务的重试沿用提示词。只在首次提交模拟失败或部分成功。
            private final java.util.Set<String> tried = ConcurrentHashMap.newKeySet();

            @Override
            public String submit(String model, String prompt, int count, String size, List<String> references) {
                boolean first = prompt.startsWith("V21") && tried.add(prompt);
                boolean fail = prompt.contains("V2失败") || (first && prompt.contains("先失败"));
                boolean partial = prompt.contains("V2部分") || (first && prompt.contains("先部分"));
                return (partial ? count - 1 : count) + (fail ? ".F." : ".S.") + System.nanoTime();
            }

            @Override
            public JsonNode query(String id) {
                if (id.contains(".F.")) return json.createObjectNode().put("task_status", "FAILED");
                var result = json.createObjectNode().put("task_status", "SUCCEEDED");
                var choices = result.putArray("choices");
                for (int i = 0; i < Integer.parseInt(id.substring(0, 1)); i++) {
                    String folder = i % 2 == 0 ? "recent-templates" : "redesign";
                    choices.addObject().put("image", "gallery/" + folder + "/neon-umbrella.webp");
                }
                return result;
            }
        };
    }

    @Bean
    @Primary
    public ImageTaskStorage inMemoryOSS(ImageGenerationProperties properties, QwenImageClient client) {
        return new ImageTaskStorage(properties, client) {
            private final Map<String, StoredImage> images = new ConcurrentHashMap<>();

            @Override
            public void saveOutput(ImageFile file, String url, String completed) {
                try (InputStream stream = new ClassPathResource(url).getInputStream()) {
                    save(file, stream.readAllBytes(), "webp", LocalDate.now());
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            }

            @Override
            public void save(ImageFile file, byte[] bytes, String ext, LocalDate day) {
                String key = (file.getTaskId() == null ? "reference" : "image") + "/" + day + "/" + file.getId() + "." + ext;
                file.setObjectKey(key);
                images.put(key, new StoredImage(new ByteArrayResource(bytes), bytes.length, "image/" + ext));
            }

            @Override
            public String sign(ImageFile file, Date expiresAt) {
                return "http://127.0.0.1/test/" + file.getId();
            }

            @Override
            public StoredImage readWithMetadata(ImageFile file) {
                if (file.getObjectKey().startsWith("gallery/")) return super.readWithMetadata(file);
                return images.get(file.getObjectKey());
            }

            @Override
            public boolean delete(ImageFile file) {
                images.remove(file.getObjectKey());
                return true;
            }
        };
    }
}
