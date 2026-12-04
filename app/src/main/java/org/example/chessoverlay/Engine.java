package org.example.chessoverlay;
import java.io.*;
import java.util.*;
import java.util.regex.*;

final class Engine implements Closeable {
    static final class Line {
        final String move; final int cp; final int depth; final String score;
        Line(String move,int cp,int depth,String score){this.move=move;this.cp=cp;this.depth=depth;this.score=score;}
    }
    private final Process proc; private final BufferedReader in; private final BufferedWriter out;
    Engine(File executable)throws IOException{
        proc=new ProcessBuilder(executable.getAbsolutePath()).redirectErrorStream(true).start();
        in=new BufferedReader(new InputStreamReader(proc.getInputStream()));out=new BufferedWriter(new OutputStreamWriter(proc.getOutputStream()));
        send("uci");until("uciok");send("setoption name Threads value 2");send("setoption name Hash value 24");send("setoption name MultiPV value 3");send("isready");until("readyok");
    }
    private void send(String s)throws IOException{out.write(s);out.newLine();out.flush();}
    private String read()throws IOException{String s=in.readLine();if(s==null||s.contains("CRITICAL ERROR"))throw new IOException("Stockfish: "+s);return s.trim();}
    private void until(String key)throws IOException{while(!read().startsWith(key)){}}
    private void position(String root,List<String> moves)throws IOException{send("position "+(root==null?"startpos":"fen "+root)+(moves.isEmpty()?"":" moves "+String.join(" ",moves)));}
    List<String> legal(String root,List<String> moves)throws IOException{
        position(root,moves);send("go perft 1");List<String> all=new ArrayList<>();
        Pattern p=Pattern.compile("^([a-h][1-8][a-h][1-8][qrbn]?):\\s*1\\s*$");
        while(true){String s=read();if(s.startsWith("Nodes searched:"))break;Matcher m=p.matcher(s);if(m.matches())all.add(m.group(1));}
        return all;
    }
    void analyze(String root,List<String> moves,int count,int depth,int ms,
                 java.util.function.BooleanSupplier active,java.util.function.Consumer<List<Line>> publish)throws IOException{
        send("setoption name MultiPV value "+count);
        position(root,moves);send("go depth "+depth+" movetime "+ms);
        boolean stopped=false;int published=0;
        Pattern p=Pattern.compile("\\bdepth (\\d+).*?\\bmultipv (\\d+).*?\\bscore (cp|mate) (-?\\d+).*?\\bpv ([a-h][1-8][a-h][1-8][qrbn]?)");
        Map<Integer,TreeMap<Integer,Line>> levels=new TreeMap<>();String fallback="";
        while(true){
            if(!active.getAsBoolean()&&!stopped){send("stop");stopped=true;}
            String s=read();if(s.startsWith("bestmove")){String[] a=s.split("\\s+");if(a.length>1)fallback=a[1];break;}
            Matcher m=p.matcher(s);if(!m.find()||s.contains("upperbound")||s.contains("lowerbound"))continue;
            int d=Integer.parseInt(m.group(1)),rank=Integer.parseInt(m.group(2)),n=Integer.parseInt(m.group(4));boolean mate=m.group(3).equals("mate");int cp=mate?(n>0?100000-n*100:-100000-n*100):n;
            levels.computeIfAbsent(d,k->new TreeMap<>()).put(rank,new Line(m.group(5),cp,d,mate?"M"+n:String.format(Locale.US,"%+.2f",n/100.0)));
            TreeMap<Integer,Line> level=levels.get(d);
            if(!stopped && d>=4 && d>=published+3 && level.size()==count){publish.accept(new ArrayList<>(level.values()));published=d;}
        }
        TreeMap<Integer,Line> best=null;int max=0;
        for(TreeMap<Integer,Line> l:levels.values())if(l.containsKey(1)&&l.size()>=max){max=l.size();best=l;}
        if(best!=null&&!stopped&&active.getAsBoolean())publish.accept(new ArrayList<>(best.values()));
    }
    public void close(){proc.destroyForcibly();}
}
