# Visual search repairs

**Fixed and tested.** The CLIP ViT-B-32 model with laion2b_s34b_b79k weights encodes image pixels and description queries in a shared 512-dimensional space. The configured local weights correspond to repository revision 1a25a446712ba5ee05982a381eed697ef9b435cf. Document embeddings remain in their own FAISS store. Search by uploaded image validates and decodes the image without writing it into the library.

In the real-model HTTP benchmark, the mountain illustration, cat drawing and red car illustration each placed first for their corresponding text query. Every visual filename was randomized. An image query returned its previously indexed duplicate at rank 1 after independent indexing. An additional real-model smoke sorted red and blue images by pixel content and produced a 1.0 cosine self-match. In the running browser, “anime” displayed an indexed image with visual similarity 0.26.

Image findings are based on a small labeled illustration set and observed existing image results. Anime relevance was inspected through the returned ranking and visual interface. Handwritten-note recognition and broad photo-domain performance remain unmeasured.
