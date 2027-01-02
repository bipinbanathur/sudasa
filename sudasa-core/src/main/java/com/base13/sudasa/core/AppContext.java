package com.base13.sudasa.core;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.SQLException;
import com.base13.sudasa.core.ai.AiService;
import com.base13.sudasa.core.ai.Secrets;
import com.base13.sudasa.core.knowledge.KnowledgeBase;
import com.base13.sudasa.core.news.NewsService;
import com.base13.sudasa.core.posts.PostService;
import com.base13.sudasa.core.study.StudyService;

/** Opens the user's data, holds it exclusively, and hands out the services. */
public final class AppContext implements AutoCloseable {

    /** Another copy of SuDasa already has this data open. */
    public static final class AlreadyRunningException extends IOException {
        private static final long serialVersionUID = 1L;
        AlreadyRunningException() { super("SuDasa is already open. Please use the window that is already running."); }
    }

    private final AppPaths paths;
    private final FileChannel lockChannel;
    private final BackupService backups;
    private Database db;
    private Workspace workspace;
    private Settings settings;
    private PlanService plans;
    private StudyService studies;
    private NewsService news;
    private com.base13.sudasa.core.library.ReferenceService reference;
    private PostService posts;
    private AiService ai;
    private final KnowledgeBase knowledge;
    private InstructionFiles instructions;

    public AppContext(AppPaths paths) throws IOException, SQLException {
        this.paths = paths;
        paths.create();
        lockChannel = FileChannel.open(paths.lockFile(), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            FileLock lock;
            try {
                lock = lockChannel.tryLock();
            } catch (OverlappingFileLockException e) {
                lock = null;
            }
            if (lock == null) throw new AlreadyRunningException();
            backups = new BackupService(paths);
            KnowledgeBase index = new KnowledgeBase(paths.index());
            try {
                open();
            } catch (IOException | SQLException | RuntimeException e) {
                index.close();
                throw e;
            }
            knowledge = index;
        } catch (IOException | SQLException | RuntimeException e) {
            lockChannel.close();
            throw e;
        }
    }

    private void open() throws IOException, SQLException {
        Database opened = new Database(paths.database());
        try {
            Workspace w = new Workspace(opened, new DocumentStore(paths.documents()));
            w.registerModules(ModuleRegistry.standard());
            InstructionFiles i = new InstructionFiles(paths.instructions());
            i.createDefaults();
            db = opened;
            workspace = w;
            settings = new Settings(opened);
            plans = new PlanService(opened);
            instructions = i;
            studies = new StudyService(opened, w, i);
            news = new NewsService(opened, w, i);
            reference = new com.base13.sudasa.core.library.ReferenceService(opened);
            posts = new PostService(opened, w, i, settings);
            ai = new AiService(opened, settings, new Secrets(paths.secrets()));
        } catch (IOException | SQLException | RuntimeException e) {
            opened.close();
            throw e;
        }
    }

    public AppPaths paths() { return paths; }
    public Workspace workspace() { return workspace; }
    public StudyService studies() { return studies; }
    public NewsService news() { return news; }
    public com.base13.sudasa.core.library.ReferenceService reference() { return reference; }
    public PostService posts() { return posts; }
    public AiService ai() { return ai; }
    public KnowledgeBase knowledge() { return knowledge; }
    public PlanService plans() { return plans; }
    public Settings settings() { return settings; }
    public InstructionFiles instructions() { return instructions; }

    /** Every folder to search: those in Settings and those linked to domains and topics. */
    public java.util.List<Path> studyFolders() throws SQLException {
        java.util.Set<Path> all = new java.util.LinkedHashSet<>();
        settings.knowledgeFolders().forEach(f -> all.add(Path.of(f.path())));
        all.addAll(studies.linkedFolders());
        return java.util.List.copyOf(all);
    }

    /** Every folder whose documents can be searched: the study folders and those of Reference. */
    public java.util.List<Path> indexedFolders() throws SQLException {
        java.util.Set<Path> all = new java.util.LinkedHashSet<>(studyFolders());
        reference.categories().forEach(c -> all.add(c.folder()));
        return java.util.List.copyOf(all);
    }

    public Path backup(Path folder) throws IOException, SQLException { return backups.backup(db, folder); }

    /** Replaces all data with a backup, after saving the current data as a backup of its own, which is returned. */
    public Path restore(Path zip) throws IOException, SQLException {
        Path staged = backups.prepareRestore(zip);
        Path safety;
        try {
            safety = backup(paths.backups());
        } catch (IOException | SQLException | RuntimeException e) {
            BackupService.deleteTree(staged);
            throw e;
        }
        db.close();
        try {
            backups.apply(staged);
        } finally {
            open();
        }
        return safety;
    }

    @Override public void close() throws SQLException, IOException {
        try {
            db.close();
            knowledge.close();
        } finally {
            lockChannel.close();
        }
    }
}
