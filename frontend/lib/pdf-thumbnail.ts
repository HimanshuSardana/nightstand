import { putCover, type Book } from "./api";

type PdfPage = {
  getViewport: (options: { scale: number }) => { width: number; height: number };
  render: (options: { canvasContext: CanvasRenderingContext2D; viewport: unknown }) => {
    promise: Promise<void>;
  };
};

type PdfDocument = {
  numPages: number;
  getPage: (page: number) => Promise<PdfPage>;
  destroy: () => void;
};

type PdfJs = {
  GlobalWorkerOptions: { workerSrc: string };
  getDocument: (options: { url: string }) => { promise: Promise<PdfDocument> };
};

// Loaded by url, so the bundler leaves the vendored build alone.
const importByUrl = new Function("url", "return import(url)") as (url: string) => Promise<PdfJs>;

let loading: Promise<PdfJs> | null = null;

function loadPdfJs(): Promise<PdfJs> {
  loading ??= importByUrl("/vendor/pdfjs/pdf.min.mjs").then((module) => {
    module.GlobalWorkerOptions.workerSrc = "/vendor/pdfjs/pdf.worker.min.mjs";
    return module;
  });
  return loading;
}

// drawFirstPage renders a PDF's first page into a PNG blob, at most `width`
// wide: the library uses it as a cover, which the server has no way to draw.
export async function drawFirstPage(fileUrl: string, width = 420): Promise<Blob | null> {
  const pdfjs = await loadPdfJs();
  const document = await pdfjs.getDocument({ url: fileUrl }).promise;
  try {
    const page = await document.getPage(1);
    const unscaled = page.getViewport({ scale: 1 });
    const scale = Math.min(width / unscaled.width, 3);
    const viewport = page.getViewport({ scale });
    const canvas = window.document.createElement("canvas");
    canvas.width = Math.floor(viewport.width);
    canvas.height = Math.floor(viewport.height);
    const context = canvas.getContext("2d");
    if (!context) return null;
    await page.render({ canvasContext: context, viewport }).promise;
    return await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, "image/png"));
  } finally {
    document.destroy();
  }
}

// ensureCover draws and uploads a PDF's first page when the book has no cover.
// A book that fails is left alone; the card keeps its title placeholder.
export async function ensurePdfCover(book: Book): Promise<Book | null> {
  const image = await drawFirstPage(book.fileUrl);
  if (!image) return null;
  return putCover(book.id, image);
}
