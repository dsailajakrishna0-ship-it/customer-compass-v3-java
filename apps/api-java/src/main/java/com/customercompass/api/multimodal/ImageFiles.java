package com.customercompass.api.multimodal;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.Yaml;

/**
 * Finding and reading image files, with the limits that keep an untrusted picture from doing harm
 * (the Python edition's {@code app/multimodal/images.py}). None of it needs a model:
 *
 * <ul>
 *   <li>only {@code .png}, {@code .jpg}, {@code .jpeg} and {@code .pdf} files are read, and a file
 *       bigger than {@code IMAGE_MAX_BYTES} is refused;
 *   <li>the real format is read from the bytes (Java's ImageIO), never from the file name, and only
 *       PNG and JPEG are accepted;
 *   <li>a picture of more than {@link #MAX_PIXELS} pixels is refused from its header, before it is
 *       decoded (a decompression bomb is a small file with a huge canvas);
 *   <li>a PDF is read with Apache PDFBox (already a dependency for text PDFs) one page at a time,
 *       at most {@code IMAGE_MAX_PAGES} pages, each page drawn as a PNG;
 *   <li>a path that came out of the index is only opened if it is inside the images folder.
 * </ul>
 *
 * The title and company of a picture sit in a small sidecar file next to it, {@code
 * <name>.meta.yaml}, the same convention as the PDF, Word and Excel documents.
 */
@Component
public class ImageFiles {

  static final Set<String> SUPPORTED_SUFFIXES = Set.of(".png", ".jpg", ".jpeg", ".pdf");
  static final String SIDECAR_SUFFIX = ".meta.yaml";
  public static final long MAX_PIXELS = 25_000_000L;

  /** A PDF page is drawn at 108 dpi (the Python edition's 1.5x scale): readable text, modest. */
  static final float PDF_DPI = 108f;

  private static final Map<String, String> MIME = Map.of("png", "image/png", "jpeg", "image/jpeg");

  private final MultimodalProperties properties;

  public ImageFiles(MultimodalProperties properties) {
    this.properties = properties;
  }

  // ------------------------------------------------------------------ where the pictures are

  /** The folder of pictures: IMAGES_DIR, or sample-data/images above the working directory. */
  public Path directory() {
    if (!properties.imagesDir().isBlank()) {
      return Path.of(properties.imagesDir()).toAbsolutePath().normalize();
    }
    for (Path at = Path.of("").toAbsolutePath(); at != null; at = at.getParent()) {
      Path candidate = at.resolve("sample-data").resolve("images");
      if (Files.isDirectory(candidate)) {
        return candidate;
      }
    }
    throw new IllegalStateException(
        "Could not find sample-data/images. Set IMAGES_DIR to the folder of pictures.");
  }

  /** The folder {@code sourcePath} is relative to: two levels above the images folder. */
  static Path rootOf(Path directory) {
    Path root = directory;
    for (int i = 0; i < 2 && root.getParent() != null; i++) {
      root = root.getParent();
    }
    return root;
  }

  // ------------------------------------------------------------------ listing

  /**
   * Every picture in one folder (not its subfolders), in file-name order. A PDF gives one source
   * per page, up to {@code IMAGE_MAX_PAGES} pages.
   */
  public List<ImageSource> list() throws IOException {
    return list(directory());
  }

  public List<ImageSource> list(Path directory) throws IOException {
    Path dir = directory.toAbsolutePath().normalize();
    if (!Files.isDirectory(dir)) {
      throw new IllegalStateException("Could not find the images folder " + dir + ".");
    }
    Path root = rootOf(dir);
    var found = new ArrayList<ImageSource>();
    List<Path> files;
    try (var stream = Files.list(dir)) {
      files = stream.filter(Files::isRegularFile).sorted().toList();
    }
    for (Path file : files) {
      String name = file.getFileName().toString();
      if (name.endsWith(SIDECAR_SUFFIX) || !supported(name)) {
        continue;
      }
      Map<?, ?> meta = sidecar(file);
      String title = meta.get("title") instanceof String t && !t.isBlank() ? t : stem(name);
      String company = meta.get("company") instanceof String c ? c : null;
      String relative = root.relativize(file).toString().replace('\\', '/');
      if (name.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
        int pages = Math.min(pdfPages(file), properties.imageMaxPages());
        for (int page = 1; page <= pages; page++) {
          found.add(new ImageSource(relative, title, company, file, page));
        }
      } else {
        found.add(new ImageSource(relative, title, company, file, null));
      }
    }
    return found;
  }

  private static boolean supported(String name) {
    int dot = name.lastIndexOf('.');
    return dot >= 0 && SUPPORTED_SUFFIXES.contains(name.substring(dot).toLowerCase(Locale.ROOT));
  }

  private static String stem(String name) {
    int dot = name.lastIndexOf('.');
    return dot < 0 ? name : name.substring(0, dot);
  }

  private static Map<?, ?> sidecar(Path file) throws IOException {
    Path side = file.resolveSibling(stem(file.getFileName().toString()) + SIDECAR_SUFFIX);
    if (!Files.isRegularFile(side)) {
      return Map.of();
    }
    Object loaded = new Yaml().load(Files.readString(side));
    return loaded instanceof Map<?, ?> map ? map : Map.of();
  }

  private static int pdfPages(Path file) throws IOException {
    try (PDDocument document = Loader.loadPDF(file.toFile())) {
      return document.getNumberOfPages();
    }
  }

  // ------------------------------------------------------------------ reading

  /** The bytes to send to a vision model: a checked PNG or JPEG, or a PDF page drawn as a PNG. */
  public LoadedImage read(ImageSource source) {
    String name = source.path().getFileName().toString();
    long limit = properties.imageMaxBytes();
    try {
      long size = Files.size(source.path());
      if (size > limit) {
        throw new ImageRejectedException(
            name + " is " + size + " bytes; the limit is " + limit + " (IMAGE_MAX_BYTES).");
      }
      LoadedImage loaded =
          name.toLowerCase(Locale.ROOT).endsWith(".pdf")
              ? drawPdfPage(source)
              : checkPicture(Files.readAllBytes(source.path()), name);
      if (loaded.data().length > limit) {
        throw new ImageRejectedException(
            name + " gives " + loaded.data().length + " bytes of picture; the limit is " + limit);
      }
      return loaded;
    } catch (IOException e) {
      throw new ImageRejectedException(
          name + " could not be read (" + e.getClass().getSimpleName() + ").", e);
    }
  }

  /**
   * A PNG or JPEG, checked from its bytes: the real format, the size from the header (nothing is
   * decoded yet), then one decode, subsampled so a large picture stays cheap, to catch a broken or
   * truncated file.
   */
  static LoadedImage checkPicture(byte[] data, String name) {
    try (ImageInputStream stream = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
      var readers = ImageIO.getImageReaders(stream);
      if (!readers.hasNext()) {
        throw new ImageRejectedException(name + " is not a PNG or JPEG picture (found unknown).");
      }
      ImageReader reader = readers.next();
      try {
        String format = reader.getFormatName().toLowerCase(Locale.ROOT);
        if (format.equals("jpg")) {
          format = "jpeg";
        }
        if (!MIME.containsKey(format)) {
          throw new ImageRejectedException(
              name + " is not a PNG or JPEG picture (found " + format + ").");
        }
        reader.setInput(stream, true, true);
        long width = reader.getWidth(0);
        long height = reader.getHeight(0);
        if (width * height > MAX_PIXELS) {
          throw new ImageRejectedException(
              name + " is " + width + "x" + height + " pixels; the limit is " + MAX_PIXELS);
        }
        ImageReadParam param = reader.getDefaultReadParam();
        int step = (int) Math.max(1, Math.ceil(Math.sqrt((double) (width * height) / 1_000_000d)));
        param.setSourceSubsampling(step, step, 0, 0);
        reader.read(0, param); // a broken or truncated file fails here
        return new LoadedImage(data, MIME.get(format));
      } finally {
        reader.dispose();
      }
    } catch (ImageRejectedException e) {
      throw e;
    } catch (IOException | RuntimeException e) {
      throw new ImageRejectedException(
          name + " could not be read as a picture (" + e.getClass().getSimpleName() + ").", e);
    }
  }

  private LoadedImage drawPdfPage(ImageSource source) {
    String name = source.path().getFileName().toString();
    if (source.page() == null) {
      throw new ImageRejectedException(name + ": a PDF is read one page at a time.");
    }
    try (PDDocument document = Loader.loadPDF(source.path().toFile())) {
      BufferedImage page = new PDFRenderer(document).renderImageWithDPI(source.page() - 1, PDF_DPI);
      if ((long) page.getWidth() * page.getHeight() > MAX_PIXELS) {
        throw new ImageRejectedException(
            name + " page " + source.page() + " is too large to read.");
      }
      var out = new ByteArrayOutputStream();
      ImageIO.write(page, "png", out);
      return new LoadedImage(out.toByteArray(), "image/png");
    } catch (ImageRejectedException e) {
      throw e;
    } catch (IOException | RuntimeException e) {
      throw new ImageRejectedException(
          name
              + " page "
              + source.page()
              + " could not be drawn ("
              + e.getClass().getSimpleName()
              + ").",
          e);
    }
  }

  // ------------------------------------------------------------------ a path from the index

  /**
   * The picture a retrieved chunk came from, or null. The path comes out of the index (and so, in
   * the end, from a file name), so it is only opened if it is a supported picture INSIDE the images
   * folder.
   */
  public ImageSource resolve(String sourcePath, Integer page) {
    try {
      Path directory = directory().toRealPath();
      Path candidate = rootOf(directory).resolve(sourcePath).normalize();
      if (!Files.isRegularFile(candidate)) {
        return null;
      }
      Path real = candidate.toRealPath();
      if (!real.startsWith(directory) || !supported(real.getFileName().toString())) {
        return null;
      }
      Map<?, ?> meta = sidecar(real);
      String title =
          meta.get("title") instanceof String t && !t.isBlank()
              ? t
              : stem(real.getFileName().toString());
      String company = meta.get("company") instanceof String c ? c : null;
      return new ImageSource(sourcePath, title, company, real, page);
    } catch (IOException | RuntimeException e) {
      return null;
    }
  }
}
