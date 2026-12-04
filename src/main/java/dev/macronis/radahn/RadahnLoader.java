package dev.macronis.radahn;

import io.papermc.paper.plugin.loader.PluginClasspathBuilder;
import io.papermc.paper.plugin.loader.PluginLoader;
import io.papermc.paper.plugin.loader.library.impl.MavenLibraryResolver;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.repository.RemoteRepository;

/**
 * Pulls the database libraries at startup instead of shading them,
 * keeps the jar tiny and avoids clashing with other plugins' copies.
 */
@SuppressWarnings("UnstableApiUsage")
public final class RadahnLoader implements PluginLoader {

    private static final String[] LIBRARIES = {
            "com.zaxxer:HikariCP:7.1.0",
            "org.xerial:sqlite-jdbc:3.54.1.0",
            "org.mariadb.jdbc:mariadb-java-client:3.5.11"
    };

    @Override
    public void classloader(PluginClasspathBuilder classpath) {
        var resolver = new MavenLibraryResolver();
        resolver.addRepository(new RemoteRepository.Builder("central", "default",
                MavenLibraryResolver.MAVEN_CENTRAL_DEFAULT_MIRROR).build());

        for (String lib : LIBRARIES) {
            resolver.addDependency(new Dependency(new DefaultArtifact(lib), null));
        }
        classpath.addLibrary(resolver);
    }
}
