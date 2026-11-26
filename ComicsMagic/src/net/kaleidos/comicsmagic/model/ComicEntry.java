package net.kaleidos.comicsmagic.model;

import androidx.documentfile.provider.DocumentFile;

public final class ComicEntry {
	private final DocumentFile document;
	private final String name;
	private final String uri;
	private final boolean directory;

	public ComicEntry(DocumentFile document, String name, boolean directory) {
		this.document = document;
		this.name = name;
		this.uri = document.getUri().toString();
		this.directory = directory;
	}

	public DocumentFile getDocument() {
		return document;
	}

	public String getName() {
		return name;
	}

	public String getUri() {
		return uri;
	}

	public boolean isDirectory() {
		return directory;
	}
}
