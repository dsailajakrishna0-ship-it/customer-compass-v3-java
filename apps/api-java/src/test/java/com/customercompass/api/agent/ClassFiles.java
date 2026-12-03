package com.customercompass.api.agent;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Reads which classes a compiled class refers to, from the class file's constant pool: a class that
 * calls a method of another class, builds it, casts to it or catches it names it there. It is a
 * small stand-in for ArchUnit (not a dependency of this project) and answers one question for the
 * convention test: "does this class use that one?". A type that only appears in a field or method
 * signature is not counted, and neither is a constant the compiler inlined.
 */
final class ClassFiles {

  private ClassFiles() {}

  /** The internal names ({@code com/acme/Foo}) of every class the given class refers to. */
  static Set<String> referencedClasses(Class<?> type) {
    String resource = type.getName().replace('.', '/') + ".class";
    try (InputStream raw = type.getClassLoader().getResourceAsStream(resource)) {
      if (raw == null) {
        throw new IllegalStateException("no class file for " + type.getName());
      }
      return referencedClasses(new DataInputStream(raw));
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  private static Set<String> referencedClasses(DataInputStream in) throws IOException {
    in.readInt(); // magic
    in.readUnsignedShort(); // minor
    in.readUnsignedShort(); // major
    int count = in.readUnsignedShort();
    Map<Integer, String> utf8 = new HashMap<>();
    Map<Integer, Integer> classNameIndex = new HashMap<>();
    for (int i = 1; i < count; i++) {
      int tag = in.readUnsignedByte();
      switch (tag) {
        case 1 -> utf8.put(i, in.readUTF());
        case 3, 4 -> in.readInt();
        case 5, 6 -> {
          in.readLong();
          i++; // long and double take two slots
        }
        case 7 -> classNameIndex.put(i, in.readUnsignedShort());
        case 8, 16, 19, 20 -> in.readUnsignedShort();
        case 9, 10, 11, 12, 17, 18 -> in.readInt();
        case 15 -> {
          in.readUnsignedByte();
          in.readUnsignedShort();
        }
        default -> throw new IllegalStateException("unknown constant pool tag " + tag);
      }
    }
    var names = new LinkedHashSet<String>();
    for (int nameIndex : classNameIndex.values()) {
      String name = utf8.get(nameIndex);
      if (name != null && !name.startsWith("[")) {
        names.add(name);
      }
    }
    return names;
  }
}
