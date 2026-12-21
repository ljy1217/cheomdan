import java.io.*;import java.util.*;import java.util.zip.*;import org.objectweb.asm.*;
public class GenMod{
 static void vi(OutputStream o,int v)throws IOException{while((v&~127)!=0){o.write(v&127|128);v>>>=7;}o.write(v);}
 static void by(OutputStream o,int f,byte[] b)throws IOException{vi(o,f<<3|2);vi(o,b.length);o.write(b);}
 public static void main(String[] a)throws Exception{
  Map<String,List<String[]>> m=new TreeMap<>();
  try(ZipFile z=new ZipFile(a[0])){for(var e:Collections.list(z.entries())){if(!e.getName().endsWith(".class"))continue;
   int[] k={0};String[] xs={""};
   String n=new ClassReader(z.getInputStream(e).readAllBytes()){}.getClassName();
   new ClassReader(z.getInputStream(e).readAllBytes()).accept(new ClassVisitor(Opcodes.ASM9){public AnnotationVisitor visitAnnotation(String d,boolean v){if(!d.equals("Lkotlin/Metadata;"))return null;return new AnnotationVisitor(Opcodes.ASM9){public void visit(String nm,Object val){if(nm.equals("k"))k[0]=(Integer)val;if(nm.equals("xs"))xs[0]=(String)val;}};}},ClassReader.SKIP_CODE);
   if(k[0]==2||k[0]==5){int i=n.lastIndexOf('/');String p=i<0?"":n.substring(0,i);String f=k[0]==5?xs[0].substring(xs[0].lastIndexOf('/')+1):null;
    m.computeIfAbsent(p.replace('/','.'),q->new ArrayList<>()).add(new String[]{n.substring(i+1),f});}
  }}
  var mod=new ByteArrayOutputStream();
  for(var e:m.entrySet()){var l=e.getValue();l.sort((x,y)->Boolean.compare(x[1]==null,y[1]==null));
   var b=new ByteArrayOutputStream();by(b,1,e.getKey().getBytes());List<String> fs=new ArrayList<>();var ids=new ByteArrayOutputStream();
   for(var s:l){by(b,2,s[0].getBytes());int id=0;if(s[1]!=null){if(!fs.contains(s[1]))fs.add(s[1]);id=fs.indexOf(s[1])+1;vi(ids,id);}}
   if(ids.size()>0)by(b,3,ids.toByteArray());for(var f:fs)by(b,4,f.getBytes());by(mod,1,b.toByteArray());}
  var d=new DataOutputStream(new FileOutputStream(a[1]));d.writeInt(3);d.writeInt(2);d.writeInt(4);d.writeInt(0);d.writeInt(0);d.write(mod.toByteArray());d.close();
  System.out.println(m.size()+" packages");}}
