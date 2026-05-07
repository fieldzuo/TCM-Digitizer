package com.tcm.indexing.service;

import com.tcm.indexing.config.FileConfig;
import com.tcm.indexing.entity.Book;
import com.tcm.indexing.entity.Chapter;
import com.tcm.indexing.repository.BookRepository;
import com.tcm.indexing.repository.ChapterRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
public class BookService {

    private final BookRepository bookRepository;
    private final ChapterRepository chapterRepository;
    private final FileConfig fileConfig;
    private final BookOrderService bookOrderService;

    private static final Set<String> IMAGE_EXTENSIONS = Set.of(".png", ".jpg", ".jpeg", ".tif", ".tiff");

    public List<Book> findAll() {
        return bookRepository.findAll();
    }

    public Optional<Book> findById(Long id) {
        return bookRepository.findById(id);
    }

    @Transactional
    public Book save(Book book) {
        return bookRepository.save(book);
    }

    @Transactional
    public void deleteById(Long id) {
        bookRepository.deleteById(id);
    }

    /**
     * 从文件系统自动导入书目
     */
    @Transactional
    public int autoImportFromFileSystem() {
        List<String> roots = fileConfig.getBookRoots() != null ? fileConfig.getBookRoots() : Collections.emptyList();

        int imported = 0;
        for (String root : roots) {
            File rootDir = new File(root);
            if (!rootDir.isDirectory()) continue;

            File[] subdirs = rootDir.listFiles(File::isDirectory);
            if (subdirs == null) continue;

            for (File subdir : subdirs) {
                if (!hasImages(subdir)) {
                    continue;
                }

                String name = subdir.getName();
                String fullPath = subdir.getAbsolutePath();

                // 检查是否已存在
                if (bookRepository.findByTitleOrDescription(name, fullPath).isPresent()) {
                    continue;
                }

                Book book = new Book();
                book.setTitle(name);
                book.setCategory("样本");
                book.setAuthor("");
                book.setDescription(fullPath);
                bookRepository.save(book);
                imported++;
            }
        }
        return imported;
    }

    /**
     * 解析书籍目录路径
     */
    public String resolveBookDir(Book book) {
        // 优先使用 filePath
        if (book.getFilePath() != null && new File(book.getFilePath()).isDirectory()) {
            return new File(book.getFilePath()).getAbsolutePath();
        }

        // 尝试从 description 解析路径
        String desc = book.getDescription();
        if (desc != null && !desc.isEmpty()) {
            File descDir = new File(desc.trim());
            if (descDir.isDirectory()) {
                return descDir.getAbsolutePath();
            }
            Pattern pattern = Pattern.compile("([A-Za-z]:\\\\[^\\r\\n]+|/[^\\r\\n]+)");
            Matcher matcher = pattern.matcher(desc);
            if (matcher.find()) {
                String candidate = matcher.group(1).trim();
                if (new File(candidate).isDirectory()) {
                    return new File(candidate).getAbsolutePath();
                }
            }
        }

        // 按书名搜索
        String title = book.getTitle();
        if (title != null && !title.isEmpty()) {
            for (String root : fileConfig.getBookRoots()) {
                File rootDir = new File(root);
                if (!rootDir.isDirectory()) continue;

                File candidate = findDirectoryByName(rootDir, title);
                if (candidate != null && hasImages(candidate)) {
                    return candidate.getAbsolutePath();
                }
            }
        }

        return null;
    }

    private File findDirectoryByName(File root, String name) {
        if (root.getName().equals(name)) {
            return root;
        }
        File[] subdirs = root.listFiles(File::isDirectory);
        if (subdirs != null) {
            for (File subdir : subdirs) {
                File found = findDirectoryByName(subdir, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    /**
     * 收集目录下所有图片
     */
    public List<String> collectImages(String bookDir) {
        List<String> images = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(Path.of(bookDir))) {
            paths.filter(Files::isRegularFile)
                    .filter(p -> {
                        String name = p.getFileName().toString().toLowerCase();
                        return IMAGE_EXTENSIONS.stream().anyMatch(name::endsWith);
                    })
                    .map(Path::toAbsolutePath)
                    .map(Path::toString)
                    .sorted()
                    .forEach(images::add);
        } catch (Exception e) {
            log.error("收集图片失败: {}", e.getMessage());
        }
        return images;
    }

    private boolean hasImages(File dir) {
        return !collectImages(dir.getAbsolutePath()).isEmpty();
    }

    /**
     * 扫描未处理的页面
     */
    public Map<String, Integer> scanUnprocessedPages(Long bookId) {
        Book book = bookRepository.findById(bookId).orElseThrow();
        String bookDir = resolveBookDir(book);
        if (bookDir == null) {
            throw new IllegalStateException("未找到书籍目录");
        }

        List<String> allImages = collectImages(bookDir);
        List<Chapter> chapters = chapterRepository.findByBookIdOrderByOrderNumAsc(bookId);

        Set<String> existingPaths = new HashSet<>();
        for (Chapter ch : chapters) {
            if (ch.getImagePath() != null) {
                String path = ch.getImagePath();
                if (new File(path).isAbsolute()) {
                    existingPaths.add(new File(path).getAbsolutePath());
                } else {
                    existingPaths.add(new File(fileConfig.getUploadDir(), path).getAbsolutePath());
                }
            }
        }

        int processed = (int) allImages.stream().filter(existingPaths::contains).count();
        int unprocessed = allImages.size() - processed;

        Map<String, Integer> result = new HashMap<>();
        result.put("total_images", allImages.size());
        result.put("processed_images", processed);
        result.put("unprocessed_images", unprocessed);
        return result;
    }

    /**
     * 添加未处理的页面
     */
    @Transactional
    public int addUnprocessedPages(Long bookId) {
        Book book = bookRepository.findById(bookId).orElseThrow();
        String bookDir = resolveBookDir(book);
        if (bookDir == null) {
            throw new IllegalStateException("未找到书籍目录");
        }

        List<String> allImages = collectImages(bookDir);
        List<Chapter> chapters = chapterRepository.findByBookIdOrderByOrderNumAsc(bookId);

        Set<String> existingPaths = new HashSet<>();
        for (Chapter ch : chapters) {
            if (ch.getImagePath() != null) {
                String path = ch.getImagePath();
                if (new File(path).isAbsolute()) {
                    existingPaths.add(new File(path).getAbsolutePath());
                } else {
                    existingPaths.add(new File(fileConfig.getUploadDir(), path).getAbsolutePath());
                }
            }
        }

        List<String> newImages = allImages.stream()
                .filter(img -> !existingPaths.contains(img))
                .collect(Collectors.toList());
        List<Integer> reservedOrders = bookOrderService.reserveNextOrderNumbers(bookId, newImages.size());

        int addCount = 0;
        for (int i = 0; i < newImages.size(); i++) {
            String img = newImages.get(i);
            String title = new File(img).getName();
            int dotIndex = title.lastIndexOf('.');
            if (dotIndex > 0) title = title.substring(0, dotIndex);

            Chapter chapter = new Chapter();
            chapter.setBook(book);
            chapter.setTitle(title);
            chapter.setLevel(3);
            chapter.setOrderNum(reservedOrders.get(i));
            chapter.setContent("");
            chapter.setSimplifiedContent("");
            chapter.setImagePath(img);
            chapterRepository.save(chapter);
            addCount++;
        }

        return addCount;
    }

    /**
     * 根据目录结构导入卷和页
     */
    @Transactional
    public Map<String, Object> importFromStructure(Long bookId, boolean createVolumes) {
        Book book = bookRepository.findById(bookId).orElseThrow();
        String bookDir = resolveBookDir(book);
        if (bookDir == null) {
            throw new IllegalStateException("未找到书籍目录");
        }

        File bookDirFile = new File(bookDir);
        File[] subdirs = bookDirFile.listFiles(File::isDirectory);

        List<Chapter> existingChapters = chapterRepository.findByBookIdOrderByOrderNumAsc(bookId);
        Set<String> existingPaths = new HashSet<>();
        Map<String, Chapter> existingByBasename = new HashMap<>();
        for (Chapter ch : existingChapters) {
            if (ch.getImagePath() != null) {
                String path = ch.getImagePath();
                String absPath = new File(path).isAbsolute() ? path : new File(fileConfig.getUploadDir(), path).getAbsolutePath();
                existingPaths.add(absPath);
                existingByBasename.put(new File(absPath).getName(), ch);
            }
        }

        int volumesCreated = 0;
        int pagesAdded = 0;

        if (subdirs == null || subdirs.length == 0) {
            // 没有子目录，创建默认卷
            subdirs = new File[]{bookDirFile};
        }

        Arrays.sort(subdirs, Comparator.comparing(File::getName));

        for (File subdir : subdirs) {
            // 创建卷
            Chapter volume = new Chapter();
            volume.setBook(book);
            volume.setTitle(subdir.getName().equals(bookDirFile.getName()) ? "01" : subdir.getName());
            volume.setLevel(1);
            volume.setOrderNum(nextReservedOrder(bookId));
            volume.setContent("");
            volume.setSimplifiedContent("");
            chapterRepository.save(volume);
            volumesCreated++;

            // 收集该子目录下的图片
            List<String> images = collectImages(subdir.getAbsolutePath());

            for (String imgPath : images) {
                String basename = new File(imgPath).getName();

                // 检查是否已存在
                if (existingByBasename.containsKey(basename)) {
                    Chapter existing = existingByBasename.get(basename);
                    existing.setParent(volume);
                    existing.setLevel(3);
                    existing.setOrderNum(nextReservedOrder(bookId));
                    existing.setImagePath(imgPath);
                    chapterRepository.save(existing);
                    continue;
                }

                if (existingPaths.contains(imgPath)) continue;

                String title = basename;
                int dotIndex = title.lastIndexOf('.');
                if (dotIndex > 0) title = title.substring(0, dotIndex);

                Chapter page = new Chapter();
                page.setBook(book);
                page.setParent(volume);
                page.setTitle(title);
                page.setLevel(3);
                page.setOrderNum(nextReservedOrder(bookId));
                page.setContent("");
                page.setSimplifiedContent("");
                page.setImagePath(imgPath);
                chapterRepository.save(page);
                pagesAdded++;
                existingPaths.add(imgPath);
            }
        }

        Map<String, Object> result = new HashMap<>();
        result.put("volumes_created", volumesCreated);
        result.put("pages_added", pagesAdded);
        return result;
    }

    private int nextReservedOrder(Long bookId) {
        return bookOrderService.reserveNextOrderNumbers(bookId, 1).get(0);
    }
}
