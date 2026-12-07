package com.customercompass.api.multimodal;

import java.nio.file.Path;

/**
 * One picture to caption: a PNG or JPEG file, or one page of a PDF.
 *
 * @param sourcePath relative to the repository root, for example {@code
 *     sample-data/images/chart.png}
 * @param page the PDF page counting from 1; null for a PNG or JPEG
 */
public record ImageSource(
    String sourcePath, String title, String companyName, Path path, Integer page) {}
