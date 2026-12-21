import java.io.*;import java.nio.file.*;import org.objectweb.asm.*;
public class AddC{public static void main(String[] a)throws Exception{int[] n={0};
 try(var s=Files.walk(Path.of(a[0]))){for(Path p:(Iterable<Path>)s.filter(x->x.toString().endsWith(".class"))::iterator){byte[] b=Files.readAllBytes(p);if(!new String(b,"ISO-8859-1").contains("androidx/compose/runtime/Composer;"))continue;
  boolean[] ch={false};ClassReader r=new ClassReader(b);ClassWriter w=new ClassWriter(0);
  r.accept(new ClassVisitor(Opcodes.ASM9,w){public MethodVisitor visitMethod(int ac,String nm,String d,String sg,String[] ex){MethodVisitor m=super.visitMethod(ac,nm,d,sg,ex);
   if(d.matches(".*Landroidx/compose/runtime/Composer;I+\\).*")&&!nm.equals("invoke")&&!nm.startsWith("<")&&!nm.contains("lambda")&&(ac&Opcodes.ACC_SYNTHETIC)==0){m.visitAnnotation("Landroidx/compose/runtime/Composable;",false).visitEnd();ch[0]=true;n[0]++;}return m;}},0);
  if(ch[0])Files.write(p,w.toByteArray());}}
 System.out.println(n[0]+" composables");}}
