module sudasa.core {
    requires transitive java.sql;
    requires java.logging;
    requires org.xerial.sqlitejdbc;
    requires org.commonmark;
    requires org.commonmark.ext.gfm.tables;
    requires org.commonmark.ext.gfm.strikethrough;
    requires org.commonmark.ext.task.list.items;
    exports sudasa.core;
}
