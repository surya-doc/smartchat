package com.smartchat.smartchat.files.conversion;

/**
 * Bounds on the work one conversion may do. Uploads are small, but their content can expand a lot
 * when decoded (a 1 MB PNG can declare a 50,000 x 50,000 canvas, a PDF can have 5,000 pages), so
 * every converter checks these before doing the expensive part.
 *
 * @param maxPixels    largest image (width x height) that is decoded
 * @param maxPdfPages  most pages rendered to images
 * @param pdfDpi       resolution PDF pages are rendered at
 * @param maxTextPages most pages read when extracting text
 */
public record ConversionLimits(long maxPixels, int maxPdfPages, int pdfDpi, int maxTextPages) {

    public static final ConversionLimits DEFAULT = new ConversionLimits(40_000_000L, 20, 110, 300);
}
