package io.github.froyln.vrng.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

import org.junit.runners.BlockJUnit4ClassRunner;
import org.junit.runners.model.InitializationError;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Runs a test that uses game classes. Mapped classes live in other packages than the originals, so
 * their package-private members are out of reach until someone opens them; in the game Fabric
 * Loader does that, here this runner's class loader does.
 */
public final class GameRunner extends BlockJUnit4ClassRunner {
	public GameRunner(Class<?> test) throws InitializationError, ClassNotFoundException {
		super(new OpeningLoader(test.getClassLoader()).loadClass(test.getName()));
	}

	private static final class OpeningLoader extends ClassLoader {
		OpeningLoader(ClassLoader parent) {
			super(parent);
		}

		@Override
		protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
			boolean game = name.startsWith("net.minecraft.");
			if (!game && !name.startsWith("io.github.froyln.vrng.")) return super.loadClass(name, resolve);
			synchronized (getClassLoadingLock(name)) {
				Class<?> loaded = findLoadedClass(name);
				if (loaded != null) return loaded;
				try (InputStream in = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
					if (in == null) throw new ClassNotFoundException(name);
					ByteArrayOutputStream bytes = new ByteArrayOutputStream();
					byte[] buffer = new byte[8192];
					for (int n; (n = in.read(buffer)) > 0; ) bytes.write(buffer, 0, n);
					byte[] code = game ? open(bytes.toByteArray()) : bytes.toByteArray();
					return defineClass(name, code, 0, code.length);
				} catch (IOException e) {
					throw new ClassNotFoundException(name, e);
				}
			}
		}
	}

	private static byte[] open(byte[] code) {
		ClassWriter out = new ClassWriter(0);
		new ClassReader(code).accept(new ClassVisitor(Opcodes.ASM9, out) {
			@Override
			public void visit(int version, int access, String name, String signature, String parent, String[] interfaces) {
				super.visit(version, open(access), name, signature, parent, interfaces);
			}

			@Override
			public FieldVisitor visitField(int access, String name, String type, String signature, Object value) {
				return super.visitField(open(access), name, type, signature, value);
			}

			@Override
			public MethodVisitor visitMethod(int access, String name, String type, String signature, String[] exceptions) {
				return super.visitMethod(name.equals("<clinit>") ? access : open(access), name, type, signature, exceptions);
			}
		}, 0);
		return out.toByteArray();
	}

	private static int open(int access) {
		return (access & Opcodes.ACC_PRIVATE) != 0 ? access : access & ~Opcodes.ACC_PROTECTED | Opcodes.ACC_PUBLIC;
	}
}
