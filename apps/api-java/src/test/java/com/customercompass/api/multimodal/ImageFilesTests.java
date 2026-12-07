package com.customercompass.api.multimodal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The rules that keep an untrusted picture from doing harm: type from the bytes, size limits,
 * pixels counted from the header, PDF pages drawn one at a time, and a path from the index opened
 * only inside the images folder. No model, no key, no network.
 */
class ImageFilesTests {

  private static final Path SAMPLES =
      Path.of("../../sample-data/images").toAbsolutePath().normalize();

  private static MultimodalProperties settings(long maxBytes, int maxPages, String dir) {
    return new MultimodalProperties("on", "", dir, maxBytes, maxPages, 2, "on", 2);
  }

  private static ImageFiles files() {
    return new ImageFiles(settings(5_000_000, 5, SAMPLES.toString()));
  }

  private static byte[] png(int width, int height, int type) throws IOException {
    var out = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(width, height, type), "png", out);
    return out.toByteArray();
  }

  private static ImageSource source(Path file, Integer page) {
    return new ImageSource("x/" + file.getFileName(), "t", null, file, page);
  }

  // ---- the sample pictures

  @Test
  void theFourSamplePicturesAreListedWithTheirTitlesInFileNameOrder() throws IOException {
    List<ImageSource> found = files().list();

    assertThat(found)
        .extracting(s -> s.path().getFileName().toString())
        .containsExactly(
            "acme-renewals-by-quarter.png",
            "goldenvalley-invoice-GV-5530.pdf",
            "harborpine-ticket-HP-2291.png",
            "northstar-account-map.png");
    assertThat(found.get(0).title()).isEqualTo("Acme Fabrication renewals per quarter chart");
    assertThat(found.get(0).companyName()).isEqualTo("Acme Fabrication");
    assertThat(found.get(0).sourcePath())
        .isEqualTo("sample-data/images/acme-renewals-by-quarter.png");
    assertThat(found.get(0).page()).isNull();
    assertThat(found.get(1).page()).isEqualTo(1); // a PDF gives one source per page
  }

  @Test
  void aSamplePngIsReadAsAPng() throws IOException {
    LoadedImage image = files().read(files().list().get(0));

    assertThat(image.mimeType()).isEqualTo("image/png");
    assertThat(image.data()).isNotEmpty();
    assertThat(image.toString()).doesNotContain("[B@").contains("image/png");
  }

  @Test
  void theScannedInvoiceHasNoTextLayerAndIsDrawnAsAPngPage() throws IOException {
    ImageSource invoice =
        files().list().stream()
            .filter(s -> s.path().toString().endsWith(".pdf"))
            .findFirst()
            .orElseThrow();

    try (PDDocument document = Loader.loadPDF(invoice.path().toFile())) {
      // why a text reader finds nothing in it: this is the point of the picture layer
      assertThat(new PDFTextStripper().getText(document).strip()).isEmpty();
    }
    LoadedImage page = files().read(invoice);

    assertThat(page.mimeType()).isEqualTo("image/png");
    assertThat(page.data().length).isBetween(10_000, 5_000_000);
  }

  // ---- what is refused

  @Test
  void aFileThatIsNotAPictureIsRefusedWhateverItsNameSays(@TempDir Path dir) throws IOException {
    Path fake = dir.resolve("chart.png");
    Files.writeString(fake, "this is text, not a picture");

    assertThatThrownBy(() -> files().read(source(fake, null)))
        .isInstanceOf(ImageRejectedException.class)
        .hasMessageContaining("chart.png");
  }

  @Test
  void aGifNamedPngIsRefusedBecauseOnlyPngAndJpegAreAccepted(@TempDir Path dir) throws IOException {
    var out = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB), "gif", out);
    Path gif = dir.resolve("looks-like.png");
    Files.write(gif, out.toByteArray());

    assertThatThrownBy(() -> files().read(source(gif, null)))
        .isInstanceOf(ImageRejectedException.class)
        .hasMessageContaining("not a PNG or JPEG");
  }

  @Test
  void aTruncatedPictureIsRefused(@TempDir Path dir) throws IOException {
    byte[] whole = png(200, 200, BufferedImage.TYPE_INT_RGB);
    Path cut = dir.resolve("cut.png");
    Files.write(cut, java.util.Arrays.copyOf(whole, whole.length / 2));

    assertThatThrownBy(() -> files().read(source(cut, null)))
        .isInstanceOf(ImageRejectedException.class);
  }

  @Test
  void aFileOverTheByteLimitIsRefusedBeforeItIsRead(@TempDir Path dir) throws IOException {
    Path big = dir.resolve("big.png");
    var noise = new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB);
    var random = new java.util.Random(7);
    for (int x = 0; x < 200; x++) {
      for (int y = 0; y < 200; y++) {
        noise.setRGB(x, y, random.nextInt(0xFFFFFF)); // noise does not compress
      }
    }
    var out = new ByteArrayOutputStream();
    ImageIO.write(noise, "png", out);
    Files.write(big, out.toByteArray());
    var small = new ImageFiles(settings(10_000, 5, dir.toString())); // 10_000 is the lowest limit

    assertThat(Files.size(big)).isGreaterThan(10_000);
    assertThatThrownBy(() -> small.read(source(big, null)))
        .isInstanceOf(ImageRejectedException.class)
        .hasMessageContaining("IMAGE_MAX_BYTES");
  }

  @Test
  void aSmallFileWithAHugeCanvasIsRefusedFromItsHeaderBeforeItIsDecoded(@TempDir Path dir)
      throws IOException {
    // 6000 x 5000 = 30 million pixels, over the limit of 25 million, but only a few KB as a 1-bit
    // PNG
    Path bomb = dir.resolve("bomb.png");
    Files.write(bomb, png(6000, 5000, BufferedImage.TYPE_BYTE_BINARY));

    assertThat(Files.size(bomb)).isLessThan(500_000);
    assertThatThrownBy(() -> files().read(source(bomb, null)))
        .isInstanceOf(ImageRejectedException.class)
        .hasMessageContaining("pixels");
  }

  @Test
  void aPdfIsReadOnePageAtATimeAndAtMostTheConfiguredPages(@TempDir Path dir) throws IOException {
    Path images = Files.createDirectories(dir.resolve("sample-data").resolve("images"));
    try (PDDocument document = new PDDocument()) {
      for (int i = 0; i < 4; i++) {
        document.addPage(new org.apache.pdfbox.pdmodel.PDPage());
      }
      document.save(images.resolve("four.pdf").toFile());
    }
    var twoPages = new ImageFiles(settings(5_000_000, 2, images.toString()));

    assertThat(twoPages.list()).extracting(ImageSource::page).containsExactly(1, 2);
    assertThatThrownBy(
            () -> twoPages.read(new ImageSource("x", "t", null, images.resolve("four.pdf"), null)))
        .isInstanceOf(ImageRejectedException.class)
        .hasMessageContaining("one page at a time");
  }

  @Test
  void unsupportedFilesAndSidecarsAreNotListed(@TempDir Path dir) throws IOException {
    Path images = Files.createDirectories(dir.resolve("sample-data").resolve("images"));
    Files.write(images.resolve("a.png"), png(40, 40, BufferedImage.TYPE_INT_RGB));
    Files.writeString(
        images.resolve("a.meta.yaml"), "title: A picture\ncompany: Acme Fabrication\n");
    Files.writeString(images.resolve("notes.txt"), "text");
    Files.write(images.resolve("b.gif"), new byte[] {1, 2, 3});

    List<ImageSource> found = new ImageFiles(settings(5_000_000, 5, images.toString())).list();

    assertThat(found).hasSize(1);
    assertThat(found.get(0).title()).isEqualTo("A picture");
  }

  // ---- a path that came out of the index

  @Test
  void aPathInsideTheImagesFolderIsOpenedAndOneOutsideIsNot(@TempDir Path dir) throws IOException {
    Path root = Files.createDirectories(dir.resolve("repo"));
    Path images = Files.createDirectories(root.resolve("sample-data").resolve("images"));
    Files.write(images.resolve("a.png"), png(40, 40, BufferedImage.TYPE_INT_RGB));
    Files.write(root.resolve("secret.png"), png(40, 40, BufferedImage.TYPE_INT_RGB));
    Files.writeString(root.resolve("passwd.txt"), "root:x:0:0");
    var inside = new ImageFiles(settings(5_000_000, 5, images.toString()));

    assertThat(inside.resolve("sample-data/images/a.png", null)).isNotNull();
    assertThat(inside.resolve("sample-data/images/../../secret.png", null)).isNull(); // ../ escape
    assertThat(inside.resolve("../repo/secret.png", null)).isNull();
    assertThat(inside.resolve("passwd.txt", null)).isNull();
    assertThat(inside.resolve("sample-data/images/missing.png", null)).isNull();
    assertThat(inside.resolve("/etc/passwd", null)).isNull();
  }

  @Test
  void aSymlinkInsideTheFolderThatPointsOutsideIsNotOpened(@TempDir Path dir) throws IOException {
    Path root = Files.createDirectories(dir.resolve("repo"));
    Path images = Files.createDirectories(root.resolve("sample-data").resolve("images"));
    Path outside = dir.resolve("outside.png");
    Files.write(outside, png(40, 40, BufferedImage.TYPE_INT_RGB));
    try {
      Files.createSymbolicLink(images.resolve("link.png"), outside);
    } catch (UnsupportedOperationException | IOException e) {
      return; // a system without symbolic links has nothing to test
    }

    assertThat(
            new ImageFiles(settings(5_000_000, 5, images.toString()))
                .resolve("sample-data/images/link.png", null))
        .isNull();
  }
}
